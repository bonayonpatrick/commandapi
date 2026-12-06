package com.example.commandapi;

import org.json.JSONException;
import org.json.JSONObject;

final class JsonUtils {

    private JsonUtils() {}

    /** {"success":false,"error":"..."}; never throws. */
    static String error(String message) {
        try {
            return new JSONObject().put("success", false).put("error", message != null ? message : "Unknown error").toString();
        } catch (JSONException e) {
            return "{\"success\":false,\"error\":\"Unknown error\"}";
        }
    }

    static String error(Exception e) { return error(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()); }
}
