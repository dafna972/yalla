package yalla.channel.gmail;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Decides whether a message really comes from one of the adults. The From header
 * is trivial to forge, so it only counts when the receiving server verified a DKIM
 * signature from the same domain (alignment). Only the topmost Authentication-Results
 * header is read: that's the one our own receiving server added. A sender can put a
 * fake one further down, and it is ignored.
 */
public class SenderCheck {

    private static final Pattern ANGLE_ADDRESS = Pattern.compile("<([^<>\\s]+@[^<>\\s]+)>\\s*$");
    private static final Pattern BARE_ADDRESS = Pattern.compile("^\\s*([^<>\\s,]+@[^<>\\s,]+)\\s*$");

    private final Set<String> allowedAddresses;
    private final String trustedAuthservId;

    /**
     * @param trustedAuthservId the receiving server's name in Authentication-Results;
     *                          for a Gmail mailbox, {@code mx.google.com}
     */
    public SenderCheck(Set<String> allowedAddresses, String trustedAuthservId) {
        this.allowedAddresses = allowedAddresses.stream()
                .map(a -> a.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        this.trustedAuthservId = trustedAuthservId;
    }

    /** The verified sender's address, or the reason the message is rejected. */
    public Verdict check(GmailMessage message) {
        if (message.count("From") != 1) {
            return new Verdict.Rejected("not exactly one From header");
        }
        Optional<String> sender = address(message.header("From").orElseThrow());
        if (sender.isEmpty()) {
            return new Verdict.Rejected("unreadable From header");
        }
        String address = sender.get();
        if (!allowedAddresses.contains(address)) {
            return new Verdict.Rejected("sender not on the allowlist");
        }
        String domain = address.substring(address.indexOf('@') + 1);
        Optional<String> authResults = message.header("Authentication-Results");
        if (authResults.isEmpty() || !authservId(authResults.get()).equalsIgnoreCase(trustedAuthservId)) {
            return new Verdict.Rejected("no Authentication-Results from the receiving server");
        }
        if (!dkimPassFor(authResults.get(), domain)) {
            return new Verdict.Rejected("no DKIM pass aligned with the From domain");
        }
        return new Verdict.Verified(address);
    }

    public sealed interface Verdict {
        record Verified(String address) implements Verdict {
        }

        record Rejected(String reason) implements Verdict {
        }
    }

    static Optional<String> address(String fromHeader) {
        Matcher m = ANGLE_ADDRESS.matcher(fromHeader);
        if (!m.find()) {
            m = BARE_ADDRESS.matcher(fromHeader);
            if (!m.find()) {
                return Optional.empty();
            }
        }
        return Optional.of(m.group(1).toLowerCase(Locale.ROOT));
    }

    private static String authservId(String authResults) {
        int semicolon = authResults.indexOf(';');
        return (semicolon < 0 ? authResults : authResults.substring(0, semicolon)).trim();
    }

    /** True if any "dkim=pass" result names the domain, as header.d=domain or header.i=...@domain. */
    private static boolean dkimPassFor(String authResults, String domain) {
        for (String result : authResults.split(";")) {
            String r = result.trim().toLowerCase(Locale.ROOT);
            if (!r.startsWith("dkim=pass")) {
                continue;
            }
            for (String token : r.split("\\s+")) {
                String signer = token.startsWith("header.d=") ? token.substring("header.d=".length())
                        : token.startsWith("header.i=") ? token.substring(token.indexOf('@') + 1)
                        : null;
                if (domain.equals(signer)) {
                    return true;
                }
            }
        }
        return false;
    }
}
