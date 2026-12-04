package shama.addon.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Discord webhook posting for alerts: the URL, an embed, the JSON payload and the HTTP send. */
public final class Webhook {
    private Webhook() {
    }

    public record WebhookConfig(String url, String username, String avatarUrl) {
        public static final String DEFAULT_USERNAME = "Shama";
        public static final String DEFAULT_AVATAR_URL = "https://i.imgur.com/W3cTqvc.png";

        public WebhookConfig(String url, String username, String avatarUrl) {
            url = normalizeRequired(url, "url");
            username = normalizeOptional(username, "Shama");
            avatarUrl = normalizeOptional(avatarUrl, "https://i.imgur.com/W3cTqvc.png");
            this.url = url;
            this.username = username;
            this.avatarUrl = avatarUrl;
        }

        public WebhookConfig(String url) {
            this(url, "Shama", "https://i.imgur.com/W3cTqvc.png");
        }

        public static boolean isValidUrl(String url) {
            try {
                URI uri = new URI(url);
                String scheme = uri.getScheme();
                return uri.getHost() != null && ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme));
            } catch (URISyntaxException var3) {
                return false;
            }
        }

        private static String normalizeRequired(String value, String fieldName) {
            String normalized = normalizeOptional(value, null);
            if (normalized == null) {
                throw new IllegalArgumentException(fieldName + " cannot be blank");
            } else {
                return normalized;
            }
        }

        private static String normalizeOptional(String value, String fallback) {
            if (value == null) {
                return fallback;
            } else {
                String normalized = value.trim();
                return normalized.isEmpty() ? fallback : normalized;
            }
        }
    }

    public record WebhookEmbed(String title, String description, Integer color, String thumbnailUrl, String imageUrl, String footerText, String footerIconUrl) {
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            add(json, "title", this.title);
            add(json, "description", this.description);
            if (this.color != null) {
                json.addProperty("color", this.color);
            }

            addNestedUrl(json, "thumbnail", this.thumbnailUrl);
            addNestedUrl(json, "image", this.imageUrl);
            if (this.footerText != null || this.footerIconUrl != null) {
                JsonObject footer = new JsonObject();
                add(footer, "text", this.footerText);
                add(footer, "icon_url", this.footerIconUrl);
                json.add("footer", footer);
            }

            return json;
        }

        private static void addNestedUrl(JsonObject root, String name, String url) {
            if (url != null && !url.isBlank()) {
                JsonObject object = new JsonObject();
                object.addProperty("url", url);
                root.add(name, object);
            }
        }

        private static void add(JsonObject root, String name, String value) {
            if (value != null && !value.isBlank()) {
                root.addProperty(name, value);
            }
        }
    }

    public static final class WebhookPayloadBuilder {
        private final List<WebhookEmbed> embeds = new ArrayList<>();
        private String content;

        public WebhookPayloadBuilder content(String content) {
            this.content = content;
            return this;
        }

        public WebhookPayloadBuilder addEmbed(WebhookEmbed embed) {
            if (embed != null) {
                this.embeds.add(embed);
            }

            return this;
        }

        public JsonObject build(WebhookConfig config) {
            if ((this.content == null || this.content.isBlank()) && this.embeds.isEmpty()) {
                throw new IllegalStateException("Webhook payload must include content or at least one embed");
            } else {
                JsonObject payload = new JsonObject();
                payload.addProperty("username", config.username());
                payload.addProperty("avatar_url", config.avatarUrl());
                if (this.content != null && !this.content.isBlank()) {
                    payload.addProperty("content", this.content);
                }

                if (!this.embeds.isEmpty()) {
                    JsonArray jsonEmbeds = new JsonArray();

                    for (WebhookEmbed embed : this.embeds) {
                        jsonEmbeds.add(embed.toJson());
                    }

                    payload.add("embeds", jsonEmbeds);
                }

                return payload;
            }
        }
    }

    public static final class WebhookService {
        private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8L)).build();

        public boolean send(WebhookConfig config, WebhookPayloadBuilder payloadBuilder) {
            JsonObject payload;
            try {
                payload = payloadBuilder.build(config);
            } catch (RuntimeException var7) {
                shama.addon.ShamaAddon.LOG.warn("[Shama] Failed to build webhook payload", var7);
                return false;
            }

            HttpRequest request = HttpRequest.newBuilder(URI.create(config.url()))
                .timeout(Duration.ofSeconds(10L))
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(payload.toString()))
                .build();

            try {
                HttpResponse<Void> response = this.httpClient.send(request, BodyHandlers.discarding());
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return true;
                }

                shama.addon.ShamaAddon.LOG.warn("[Shama] Webhook request failed with status {}", status);
            } catch (InterruptedException | IOException var8) {
                if (var8 instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }

                shama.addon.ShamaAddon.LOG.warn("[Shama] Webhook request failed", var8);
            }

            return false;
        }
    }
}
