package com.vsos.backend.service.common;

import com.vsos.backend.config.AuthProperties;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import java.util.Properties;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountProvisioningMailTest {
    @Test void sendsOneRecipientAndEscapesHtml() throws Exception {
        JavaMailSenderImpl sender = mock(JavaMailSenderImpl.class);
        when(sender.getUsername()).thenReturn("sender@example.com");
        when(sender.getPassword()).thenReturn("config ured");
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(message);
        MailService service = new MailService(sender, mock(AuthProperties.class));
        service.sendAccountProvisioning("person@example.com", "An <script>", "an@vehicsim.com", "ENGINEER", "temp123");
        verify(sender).setPassword("configured");
        verify(sender).send(message);
        message.saveChanges();
        assertEquals(1, message.getAllRecipients().length);
        assertEquals("person@example.com", message.getAllRecipients()[0].toString());
        assertEquals("[VehicSim] Thông báo cấp tài khoản", message.getSubject());
        String html = html(message);
        assertTrue(html.contains("An &lt;script&gt;"));
        assertFalse(html.contains("An <script>"));
        assertTrue(html.contains("temp123"));
    }

    @Test void missingSmtpFailsAndDoesNotPretendToSend() {
        JavaMailSenderImpl sender = mock(JavaMailSenderImpl.class);
        MailService service = new MailService(sender, mock(AuthProperties.class));
        assertThrows(IllegalStateException.class, () -> service.sendAccountProvisioning("person@example.com", "An", "an@vehicsim.com", "ENGINEER", "secret"));
        verify(sender, never()).send(any(MimeMessage.class));
    }

    private static String html(Part part) throws Exception {
        if (part.isMimeType("text/html")) return (String) part.getContent();
        Object content = part.getContent();
        if (content instanceof Multipart multi) {
            for (int i = 0; i < multi.getCount(); i++) {
                String found = html(multi.getBodyPart(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
