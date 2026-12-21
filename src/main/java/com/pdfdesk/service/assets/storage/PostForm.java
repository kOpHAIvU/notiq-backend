package com.pdfdesk.service.assets.storage;

import java.util.Map;

public record PostForm(String url, Map<String, String> fields) {}
