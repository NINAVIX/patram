package com.patram.pdf;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.util.UUID;

/** Generic UPI request; does not claim merchant status or confirm payment. */
final class UpiPaymentRequest {
    private UpiPaymentRequest() {}

    static String amount(String value) {
        if (value == null || !value.trim().matches("[0-9]{1,7}(\\.[0-9]{1,2})?"))
            throw new IllegalArgumentException("Enter a positive amount with up to two decimal places.");
        BigDecimal amount = new BigDecimal(value.trim());
        if (amount.signum() <= 0) throw new IllegalArgumentException("Enter an amount greater than zero.");
        return amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    static String build(String address, String payeeName, String amount, String note) {
        if (address == null || !address.matches("[A-Za-z0-9._-]+@[A-Za-z0-9._-]+")
                || payeeName == null || payeeName.trim().isEmpty())
            throw new IllegalArgumentException("Payment details are not configured correctly.");
        String reference = "PT" + UUID.randomUUID().toString().replace("-", "");
        // Retain a literal @ for apps that display the VPA without decoding it.
        return "upi://pay?pa=" + encode(address).replace("%40", "@")
                + "&pn=" + encode(payeeName)
                + "&am=" + amount(amount) + "&cu=INR&tr=" + reference
                + "&tn=" + encode(note);
    }

    private static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8").replace("+", "%20"); }
        catch (java.io.UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
}

