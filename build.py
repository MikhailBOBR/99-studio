"""Build with the JDK, Android SDK and Python standard library only."""
import argparse
import os
import subprocess
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
APP = ROOT / "app/src/main"
BUILD = ROOT / "build"
TOOLS = ("35.0.1", "35.0.0")
PLATFORM = "android-35"


def run(*cmd):
    # Keep project paths relative for Windows SDK tools on non-ASCII home paths.
    args = [str(x.relative_to(ROOT) if isinstance(x, Path) and x.is_relative_to(ROOT) else x)
            for x in cmd]
    subprocess.run(args, check=True, cwd=ROOT)


def android_sdk():
    candidates = [os.getenv("ANDROID_HOME"), os.getenv("ANDROID_SDK_ROOT")]
    if os.name == "nt":
        candidates += [Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk",
                       Path(os.getenv("ProgramFiles(x86)", "C:/Program Files (x86)")) / "Android/android-sdk"]
    else:
        candidates += [Path.home() / "Android/Sdk", Path.home() / "Library/Android/sdk"]
    for path in candidates:
        if not path:
            continue
        sdk = Path(path).expanduser().resolve()
        jar = sdk / "platforms" / PLATFORM / "android.jar"
        for version in TOOLS:
            tools = sdk / "build-tools" / version
            if jar.is_file() and (tools / "lib/d8.jar").is_file():
                return jar, tools
    raise SystemExit(f"Set ANDROID_HOME to an SDK with {PLATFORM} and build-tools {TOOLS}")


def sign(tools, apk, output):
    # This local development identity is never used for distributed builds.
    key = BUILD / "debug.p12"
    if not key.exists():
        run("keytool", "-genkeypair", "-keystore", key, "-alias", "debug",
            "-storepass", "android", "-keyalg", "RSA", "-keysize", 2048,
            "-validity", 3650, "-dname", "CN=Android Debug")
    signer = tools / "lib/apksigner.jar"
    run("java", "-jar", signer, "sign", "--ks", key, "--ks-pass", "pass:android",
        "--v4-signing-enabled", "false", "--out", output, apk)
    run("java", "-jar", signer, "verify", "--verbose", output)


def test(tmp):
    source = APP / "java/studio/walnut/eq"
    run("javac", "-encoding", "UTF-8", "--release", "8", "-d", tmp,
        source / "Tone.java", source / "Tuning.java", *sorted((ROOT / "tests").glob("*.java")))
    for suite in ("Test", "Response"):
        run("java", "-cp", tmp, "studio.walnut.eq." + suite)


def build(target, tmp):
    jar, tools = android_sdk()
    ext = ".exe" if os.name == "nt" else ""
    aapt = tools / ("aapt2" + ext)
    align = tools / ("zipalign" + ext)
    resources = tmp / "resources.zip"
    apk = tmp / "app.apk"
    generated = tmp / "generated"
    classes = tmp / "classes"
    for folder in (generated, classes):
        folder.mkdir()

    run(aapt, "compile", "--dir", APP / "res", "-o", resources)
    manifest = APP / "AndroidManifest.xml"
    sources = sorted((APP / "java").rglob("*.java"))
    extra = []
    if target == "debug":
        extra = ["--rename-manifest-package", "studio.walnut.eq.debug"]
    elif target == "lab":
        manifest = ROOT / "lab/AndroidManifest.xml"
        sources.append(ROOT / "lab/Measure.java")
        extra = ["--custom-package", "studio.walnut.eq"]
    run(aapt, "link", "-I", jar, "--manifest", manifest, "--java", generated,
        *extra, "-o", apk, resources)
    run("javac", "-encoding", "UTF-8", "--release", "8", "-classpath", jar,
        "-d", classes, *sources, *generated.rglob("*.java"))
    run("jar", "cf", tmp / "code.jar", "-C", classes, ".")
    run("java", "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8",
        "--min-api", 28, "--release", "--lib", jar, "--output", tmp, tmp / "code.jar")
    with zipfile.ZipFile(apk, "a") as out:
        out.write(tmp / "classes.dex", "classes.dex", compress_type=zipfile.ZIP_STORED)

    output = BUILD / f"99-studio-{target}.apk"
    aligned = output if target == "unsigned" else tmp / "aligned.apk"
    run(align, "-f", "-p", "4", apk, aligned)
    if target != "unsigned":
        sign(tools, aligned, output)
    run(align, "-c", "-p", "4", output)
    print(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=["debug", "unsigned", "test", "lab"], nargs="?", default="debug")
    args = parser.parse_args()
    BUILD.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=BUILD) as folder:
        if args.target == "test":
            test(Path(folder))
        else:
            build(args.target, Path(folder))

