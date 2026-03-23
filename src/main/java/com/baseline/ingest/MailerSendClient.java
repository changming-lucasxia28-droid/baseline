package com.baseline.ingest;

import com.mailersend.sdk.MailerSend;
import com.mailersend.sdk.MailerSendResponse;
import com.mailersend.sdk.emails.Email;
import com.mailersend.sdk.exceptions.MailerSendException;

public final class MailerSendClient {
    private final String apiKey;
    private final String fromEmail;
    private final String fromName;
    private final String toEmail;
    private final String toName;

    public MailerSendClient(String apiKey, String fromEmail, String fromName, String toEmail, String toName) {
        this.apiKey = apiKey;
        this.fromEmail = fromEmail;
        this.fromName = fromName;
        this.toEmail = toEmail;
        this.toName = toName;
    }

    public String sendDigestEmail(String subject, String html, String text) throws MailerSendException {
        Email email = new Email();
        email.setFrom(safeName(fromName), fromEmail);
        email.addRecipient(safeName(toName), toEmail);
        email.setSubject(subject);
        email.setPlain(text == null ? "" : text);
        email.setHtml(html == null ? "" : html);

        MailerSend ms = new MailerSend();
        ms.setToken(apiKey);
        MailerSendResponse response = ms.emails().send(email);
        if (response == null || response.messageId == null || response.messageId.isBlank()) {
            return "accepted";
        }
        return response.messageId;
    }

    private static String safeName(String name) {
        if (name == null || name.isBlank()) return "Baseline Digest";
        return name.trim();
    }
}
