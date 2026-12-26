package engine;

import java.util.*;
import java.util.regex.Pattern;

public final class Policy {
    private Policy() {}
    public enum Kind { PAYMENT, TRANSFER, CASH_IN, CASH_OUT, DEBIT }
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,80}");

    public record Event(String tenant, String id, long timeSec, Kind type, String account,
                        String recipient, long amountCents, long balanceBeforeCents, String phoneToken) {
        public Event {
            for (String field : new String[]{tenant, id, account, recipient, phoneToken == null ? "_" : phoneToken})
                if (field == null || !TOKEN.matcher(field).matches())
                    throw new IllegalArgumentException("Invalid identifier");
            if (type == null || timeSec < 1 || timeSec > 253402300799L || amountCents < 0 || balanceBeforeCents < 0)
                throw new IllegalArgumentException("Invalid transaction");
        }
    }

    public record Decision(String id, String action, int score, List<String> reasons,
                           int recipientAttempts1h, int phoneAccounts30d, String version) {}

    // Both feature counts include the current attempt. Scores are points, not probabilities.
    public static Decision decide(Event e, int attempts, int accounts) {
        var reasons = new ArrayList<String>();
        int score = 0;
        if (e.type == Kind.TRANSFER || e.type == Kind.CASH_OUT) {
            if (e.amountCents > 0 && e.amountCents == e.balanceBeforeCents) {
                reasons.add("FULL_BALANCE");
                score += 60;
            }
            if (e.amountCents >= 100_000_000L) {
                reasons.add("HIGH_VALUE");
                score += 25;
            }
        }
        if (attempts >= 8) {
            reasons.add("RECIPIENT_BURST");
            score += 40;
        }
        if (accounts >= 3) {
            reasons.add("SHARED_PHONE");
            score += 50;
        }
        String action = score >= 80 ? "DECLINE" : score >= 50 ? "REVIEW" : "ALLOW";
        return new Decision(e.id, action, Math.min(score, 100), List.copyOf(reasons), attempts, accounts, "v1");
    }
}
