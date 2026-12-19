package com.hrrb.acceditor;

import android.content.Context;
import android.content.SharedPreferences;

/** Shared settings and tiny two-language helper. */
final class S {
    static final String PREFS = "settings";
    static final String KEY_LANG = "lang";
    static final String KEY_AI_BASE_URL = "ai_base_url";
    static final String DEFAULT_AI_BASE_URL = "https://api.openai.com/v1";
    static final String KEY_AI_MODEL = "ai_model";
    static final String DEFAULT_AI_MODEL = "gpt-4o-mini";
    static final String KEY_AI_MODEL_TRANSLATE = "ai_model_translate";
    static final String DEFAULT_AI_MODEL_TRANSLATE = "deepseek-v4.1-flash";
    static final String KEY_AI_API_KEY = "ai_api_key";
    static final String KEY_AI_ENABLED = "ai_enabled";

    private S() {
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean fa(Context c) {
        return "fa".equals(prefs(c).getString(KEY_LANG, "fa"));
    }

    /** Returns the Persian text when the app language is Persian, otherwise the English text. */
    static String t(Context c, String fa, String en) {
        return fa(c) ? fa : en;
    }
}
