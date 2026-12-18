package com.villaai.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;

public final class SensitiveMasker {
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "apikey", "api_key", "apikeyencrypted", "password", "passwordhash",
            "secret", "accesskeysecret", "aliyunaccesskeysecret", "token", "refreshtoken"
    );

    private SensitiveMasker() {}

    public static String toMaskedJson(ObjectMapper mapper, Object obj) {
        if (obj == null) {
            return null;
        }
        try {
            JsonNode tree = mapper.valueToTree(obj);
            maskNode(tree);
            return mapper.writeValueAsString(tree);
        } catch (Exception e) {
            return null;
        }
    }

    private static void maskNode(JsonNode node) {
        if (node == null) return;
        if (node.isObject()) {
            ObjectNode obj = (ObjectNode) node;
            Iterator<Map.Entry<String, JsonNode>> fields = obj.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                String norm = entry.getKey().toLowerCase().replace("-", "").replace("_", "");
                if (SENSITIVE_KEYS.contains(norm) || norm.contains("secret") || norm.contains("password") || norm.contains("apikey")) {
                    String val = entry.getValue().asText("");
                    obj.put(entry.getKey(), val.isEmpty() ? "" : AesGcmCrypto.maskSecret(val));
                } else {
                    maskNode(entry.getValue());
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                maskNode(child);
            }
        }
    }
}
