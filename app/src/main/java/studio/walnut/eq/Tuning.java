package studio.walnut.eq;
import static studio.walnut.eq.Tone.*;

final class Tuning {
    static final String[] FULL_NAME = {
            "Meze 99 Classics · 2nd Gen", "OnePlus Buds Pro 3", "OnePlus Buds Pro 4"};
    static final String[] SHORT_NAME = {"Meze 99", "Buds Pro 3", "Buds Pro 4"};
    static final String[][] VARIANT = {{"Без вставок", "Со вставками"},
            {"Стандарт", "Мягче ВЧ", "Легче бас", "Свой EQ"},
            {"Стандарт", "Тихий звук", "Ближе голос", "Свой EQ"}};
    static final String[][] HINT = {
            {"Для наушников без акустических вставок.", "Если установлены комплектные демпферы Meze."},
            {"Сдержанный бас, ясный голос и более мягкий верх.",
                    "Ещё меньше резкости у свистящих согласных и тарелок.",
                    "Меньше напора в области 90–180 Гц. Глубокий бас остаётся.",
                    "Половина основной коррекции, если вы уже настроили звук в наушниках."},
            {"Небольшой акцент на середине с сохранением глубокого баса.",
                    "Добавляет низ на малой громкости. При повышении громкости вернитесь к стандартному "
                    + "варианту.",
                    "Выделяет голос и немного смягчает верхние частоты.",
                    "Половина основной коррекции, если вы уже настроили звук в наушниках."}};
    // Styles are offsets from a separate starting point for each headphone.
    // Preserve the original Meze coefficients and preference keys.
    static final float[][] BUDS = {{-.9f, -1.5f, -1.1f, -.3f, .2f, .6f, .2f, -.9f, -2.1f, -1.1f},
            {-.2f, -.7f, -.6f, -.2f, .3f, .6f, .4f, -.2f, -.9f, -.3f}};
    static final float[][][] EXTRA = {{new float[N], {0, 0, 0, 0, 0, 0, -.2f, -.7f, -1.1f, -.6f},
                                              {-.3f, -1.2f, -1, -.3f, 0, 0, 0, 0, 0, 0}},
            {new float[N], {1.7f, 1.2f, .5f, 0, 0, 0, 0, 0, 0, .2f},
                    {-.5f, -.6f, -.3f, 0, .3f, .7f, .5f, -.2f, -.4f, 0}}};
    // Directional response to the same track. Weaker positive corrections in
    // already pronounced regions; never amplify missing spectral content.
    static final float[][] CUT = {{1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
            {1.02f, 1.14f, 1.08f, 1, .92f, .85f, .94f, 1.18f, 1.2f, 1.12f},
            {.9f, 1.04f, 1.03f, 1, .94f, .87f, .88f, 1.02f, 1.06f, .94f}};
    static final float[][] LIFT = {{1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
            {.52f, .45f, .68f, .95f, 1, 1, .85f, .42f, .25f, .36f},
            {.86f, .68f, .8f, .96f, 1, 1, 1, .82f, .62f, .72f}};
    final int model, variant, preset;
    final float[] base;
    static String key(int model, String field) {
        return model == 0 ? field : "buds" + (model + 2) + "." + field;
    }
    Tuning(int model, int variant, int preset, float[] trim) {
        this.model = model;
        this.variant = variant;
        this.preset = preset;
        if (model == 0) {
            base = Tone.base(preset, variant == 1, trim);
            return;
        }
        base = new float[N];
        for (int i = 0; i < N; i++) {
            float stock = BUDS[model - 1][i];
            float offset = variant == 3 ? stock * .5f : stock + EXTRA[model - 1][variant][i];
            if (preset == NAME.length - 1)
                offset = 0;
            base[i] = tenth(clip(offset + STYLE[preset][i] + trim[i], -6, 6));
        }
    }
    float[] apply(float[] delta, float depth) {
        if (model == 0)
            return mix(base, delta, depth);
        float[] result = new float[N];
        for (int i = 0; i < N; i++) {
            float w = delta[i] > 0 ? LIFT[model][i] : CUT[model][i];
            if (variant == 3)
                w *= .7f;
            else if (model == 1 && variant == 1 && i >= 7 && delta[i] > 0)
                w = 0;
            else if (model == 1 && variant == 2 && i <= 2 && delta[i] > 0)
                w *= .4f;
            else if (model == 2 && variant == 1 && i < 3 && delta[i] < 0)
                w *= .72f;
            else if (model == 2 && variant == 2 && i >= 4 && i <= 6 && delta[i] < 0)
                w *= .74f;
            float adjust = clip(delta[i] * w, -2.45f, .85f);
            result[i] = tenth(clip(base[i] + depth * adjust, -6, 6));
        }
        return result;
    }
}
