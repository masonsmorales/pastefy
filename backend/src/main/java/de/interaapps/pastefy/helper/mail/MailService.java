package de.interaapps.pastefy.helper.mail;

import jakarta.activation.CommandMap;
import jakarta.activation.MailcapCommandMap;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.javawebstack.webutils.config.Config;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Locale;
import java.util.Properties;

/**
 * Sends plain-text mail over SMTP. Enabled when SMTP_HOST and SMTP_FROM are set.
 * SMTP_SECURITY: starttls (default, port 587), ssl (implicit TLS, port 465) or none (local relays only).
 */
public class MailService {
    static {
        // An older javax.mail (pulled in by the validator library) ships a META-INF/mailcap that points at
        // javax-based handlers. Register Jakarta Mail's own handlers so text/plain etc. resolve correctly.
        MailcapCommandMap map = new MailcapCommandMap();
        map.addMailcap("text/plain;; x-java-content-handler=org.eclipse.angus.mail.handlers.text_plain");
        map.addMailcap("text/html;; x-java-content-handler=org.eclipse.angus.mail.handlers.text_html");
        map.addMailcap("text/xml;; x-java-content-handler=org.eclipse.angus.mail.handlers.text_xml");
        map.addMailcap("multipart/*;; x-java-content-handler=org.eclipse.angus.mail.handlers.multipart_mixed; x-java-fallback-entry=true");
        map.addMailcap("message/rfc822;; x-java-content-handler=org.eclipse.angus.mail.handlers.message_rfc822");
        CommandMap.setDefaultCommandMap(map);
    }

    private final String host;
    private final int port;
    private final String username;
    private final String password;
    private final String from;
    private final String security;

    public MailService(Config config) {
        host = config.get("smtp.host", "");
        security = config.get("smtp.security", "starttls").toLowerCase(Locale.ROOT);
        port = config.getInt("smtp.port", "ssl".equals(security) ? 465 : 587);
        username = config.get("smtp.username", "");
        password = config.get("smtp.password", "");
        from = config.get("smtp.from", "");
    }

    public boolean isEnabled() {
        return !host.isBlank() && !from.isBlank();
    }

    public void send(String to, String subject, String body) throws MessagingException {
        if (!isEnabled())
            throw new IllegalStateException("SMTP is not configured");

        Properties props = new Properties();
        props.put("mail.smtp.host", host);
        props.put("mail.smtp.port", String.valueOf(port));
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");
        switch (security) {
            case "ssl":
                props.put("mail.smtp.ssl.enable", "true");
                props.put("mail.smtp.ssl.checkserveridentity", "true");
                break;
            case "none":
                break;
            default:
                props.put("mail.smtp.starttls.enable", "true");
                props.put("mail.smtp.starttls.required", "true");
                props.put("mail.smtp.ssl.checkserveridentity", "true");
        }

        Session session;
        if (!username.isBlank()) {
            props.put("mail.smtp.auth", "true");
            session = Session.getInstance(props, new jakarta.mail.Authenticator() {
                @Override
                protected PasswordAuthentication getPasswordAuthentication() {
                    return new PasswordAuthentication(username, password);
                }
            });
        } else {
            session = Session.getInstance(props);
        }

        MimeMessage msg = new MimeMessage(session);
        msg.setFrom(new InternetAddress(from, true));
        msg.setRecipient(Message.RecipientType.TO, new InternetAddress(to, true));
        msg.setSubject(subject, StandardCharsets.UTF_8.name());
        msg.setText(body, StandardCharsets.UTF_8.name());
        msg.setSentDate(new Date());
        Transport.send(msg);
    }
}
