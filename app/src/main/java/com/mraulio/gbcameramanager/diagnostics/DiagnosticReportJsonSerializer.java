package com.mraulio.gbcameramanager.diagnostics;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

public final class DiagnosticReportJsonSerializer {
    private final Gson gson = new GsonBuilder()
            .serializeNulls()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    public String serialize(DiagnosticReport report) {
        return gson.toJson(report);
    }
}