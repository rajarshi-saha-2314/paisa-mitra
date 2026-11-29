package com.paisamitra.identity.privacy;

/** Masking for personal data shown to people who don't own it (e.g. an agent looking up a customer). */
public final class Masking {

    private Masking() {
    }

    /** {@code "Sita Devi" -> "S*** D***"}: enough to confirm with the person in front of you, not to harvest. */
    public static String maskName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return fullName;
        }
        StringBuilder out = new StringBuilder();
        for (String part : fullName.trim().split("\\s+")) {
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(part.charAt(0)).append("***");
        }
        return out.toString();
    }

    /** {@code "+919812345678" -> "+91******5678"}. */
    public static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "******";
        }
        String prefix = phone.startsWith("+91") ? "+91" : "";
        return prefix + "******" + phone.substring(phone.length() - 4);
    }

    /** {@code "1234" -> "XXXX XXXX 1234"}, the standard masked-Aadhaar display. */
    public static String maskAadhaar(String last4) {
        return last4 == null ? null : "XXXX XXXX " + last4;
    }
}
