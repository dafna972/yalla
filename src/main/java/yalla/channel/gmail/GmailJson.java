package yalla.channel.gmail;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import yalla.channel.InboundMessage.Attachment;

/**
 * Reads a message in the Gmail API's JSON format (users.messages.get, format=full).
 * Used by the simulator to load fixtures, and by a REST-based client later.
 */
public final class GmailJson {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern CHARSET = Pattern.compile("charset=\"?([^\";\\s]+)\"?", Pattern.CASE_INSENSITIVE);

    private GmailJson() {
    }

    public static GmailMessage parse(String json) {
        JsonNode message = JSON.readTree(json);
        JsonNode payload = message.path("payload");

        List<GmailMessage.Header> headers = new ArrayList<>();
        for (JsonNode h : payload.path("headers")) {
            headers.add(new GmailMessage.Header(h.path("name").asString(), h.path("value").asString()));
        }

        List<Attachment> attachments = new ArrayList<>();
        String text = findTextAndAttachments(payload, attachments);

        return new GmailMessage(
                message.path("id").asString(),
                message.path("threadId").asString(),
                List.copyOf(headers),
                text == null ? "" : text,
                List.copyOf(attachments),
                Instant.ofEpochMilli(Long.parseLong(message.path("internalDate").asString("0"))));
    }

    /** Walks the MIME tree: the first text/plain part is the body, parts with a filename are attachments. */
    private static String findTextAndAttachments(JsonNode part, List<Attachment> attachments) {
        String filename = part.path("filename").asString("");
        String mimeType = part.path("mimeType").asString("");
        JsonNode body = part.path("body");

        if (!filename.isEmpty()) {
            attachments.add(new Attachment(
                    filename, mimeType, body.path("attachmentId").asString(), body.path("size").asLong()));
            return null;
        }
        if (mimeType.equalsIgnoreCase("text/plain") && body.has("data")) {
            byte[] bytes = Base64.getUrlDecoder().decode(body.path("data").asString());
            return new String(bytes, charsetOf(part));
        }

        String text = null;
        for (JsonNode child : part.path("parts")) {
            String found = findTextAndAttachments(child, attachments);
            if (text == null) {
                text = found;
            }
        }
        return text;
    }

    /**
     * Gmail hands over the part's raw bytes. Hebrew mail is not always UTF-8:
     * older Israeli systems still send windows-1255, so the part's own charset wins.
     */
    private static Charset charsetOf(JsonNode part) {
        for (JsonNode h : part.path("headers")) {
            if (h.path("name").asString().equalsIgnoreCase("Content-Type")) {
                Matcher m = CHARSET.matcher(h.path("value").asString());
                if (m.find()) {
                    return Charset.forName(m.group(1).toLowerCase(Locale.ROOT));
                }
            }
        }
        return StandardCharsets.UTF_8;
    }
}
