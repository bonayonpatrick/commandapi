package com.example.commandapi;

import org.json.JSONException;
import org.json.JSONObject;

final class JsonUtils {

    private JsonUtils() {}

    /** {"success":false,"error":"..."}; never throws. */
    static JSONObject error(String message) throws JSONException {
        return new JSONObject().put("success", false).put("error", message != null ? message : "Unknown error");
    }

    static JSONObject error(Exception e) throws JSONException {
        return error(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
    }
}
