package com.myogun.app;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import org.json.JSONObject;

public final class MyOgunServerHealth {

    private static final String HEALTH_URL =
        "https://www.myogun.com/api/health";

    private static final int MAX_RESPONSE_BYTES = 4096;

    private static final OkHttpClient CLIENT =
        new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build();

    public enum Result {
        HEALTHY,
        UNAVAILABLE,
        UNEXPECTED_RESPONSE,
        CONNECTION_FAILURE
    }

    private MyOgunServerHealth() {}

    public static Call createCall() {

        Request request = new Request.Builder()
            .url(HEALTH_URL)
            .get()
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .build();

        return CLIENT.newCall(request);
    }

    public static Result check() {
        return check(createCall());
    }

    public static Result check(Call call) {

        if (call == null || call.isCanceled()) {
            return Result.CONNECTION_FAILURE;
        }

        try (Response response = call.execute()) {

            int status = response.code();

            if (status >= 500 && status <= 599) {
                return Result.UNAVAILABLE;
            }

            if (status != 200) {
                return Result.UNEXPECTED_RESPONSE;
            }

            ResponseBody body = response.body();

            if (body == null ||
                    body.contentType() == null) {
                return Result.UNEXPECTED_RESPONSE;
            }

            String type = body.contentType().type();
            String subtype = body.contentType().subtype();

            if (!"application".equalsIgnoreCase(type) ||
                    !"json".equalsIgnoreCase(subtype)) {
                return Result.UNEXPECTED_RESPONSE;
            }

            if (body.contentLength() > MAX_RESPONSE_BYTES) {
                return Result.UNEXPECTED_RESPONSE;
            }

            try (
                InputStream input = body.byteStream();
                ByteArrayOutputStream output =
                    new ByteArrayOutputStream()
            ) {

                byte[] buffer = new byte[1024];

                int count;
                int total = 0;

                while ((count = input.read(buffer)) != -1) {

                    if (call.isCanceled()) {
                        return Result.CONNECTION_FAILURE;
                    }

                    total += count;

                    if (total > MAX_RESPONSE_BYTES) {
                        return Result.UNEXPECTED_RESPONSE;
                    }

                    output.write(buffer, 0, count);
                }

                String content = new String(
                    output.toByteArray(),
                    StandardCharsets.UTF_8
                );

                JSONObject json;

                try {
                    json = new JSONObject(content);
                } catch (org.json.JSONException error) {
                    return Result.UNEXPECTED_RESPONSE;
                }

                if (call.isCanceled()) {
                    return Result.CONNECTION_FAILURE;
                }

                if ("myogun".equals(
                        json.optString("service")) &&
                    "healthy".equals(
                        json.optString("status"))) {

                    return Result.HEALTHY;
                }

                return Result.UNEXPECTED_RESPONSE;
            }

        } catch (Exception error) {
            return Result.CONNECTION_FAILURE;
        }
    }
}