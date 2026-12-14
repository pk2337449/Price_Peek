package in.pricepeek;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.swing.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;

// Local desktop only. No web endpoint is registered.
final class AdminPassword {
    static void prompt() {
        SwingUtilities.invokeLater(() -> {
            try {
                showDialog();
            } catch (RuntimeException ex) {
                JOptionPane.showMessageDialog(null, "Could not update the local PricePeek database.",
                        "PricePeek", JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    private static void showDialog() {
        if (!Files.isRegularFile(Path.of("pricepeek.db"))) throw new IllegalStateException();
        var db = new JdbcTemplate(new DriverManagerDataSource("jdbc:sqlite:pricepeek.db"));
        String email = db.queryForObject("SELECT username FROM accounts WHERE admin=1", String.class);
        var password = new JPasswordField(26);
        var confirm = new JPasswordField(26);
        var message = new JLabel("Use 8 to 128 characters. Avoid spaces at either end.");
        Object[] fields = {email, "New PricePeek password", password, "Confirm password", confirm, message};
        while (JOptionPane.showOptionDialog(null, fields, "PricePeek admin password",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, null,
                new String[]{"Save password", "Cancel"}, "Save password") == 0) {
            char[] first = password.getPassword();
            char[] second = confirm.getPassword();
            password.setText("");
            confirm.setText("");
            try {
                if (!Arrays.equals(first, second)) {
                    message.setText("Passwords did not match. Please try again.");
                } else if (save(db, email, new String(first))) {
                    JOptionPane.showMessageDialog(null, "Password saved. You can now log in to PricePeek.");
                    return;
                } else {
                    message.setText("Use 8 to 128 characters with no spaces at either end.");
                }
            } finally {
                Arrays.fill(first, ' ');
                Arrays.fill(second, ' ');
            }
        }
    }

    static boolean save(JdbcTemplate db, String email, String password) {
        if (password.length() < 8 || password.length() > 128 || !password.equals(password.strip()))
            return false;
        var encoder = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
        if (db.update("UPDATE accounts SET password_hash=? WHERE username=? AND admin=1",
                encoder.encode(password), email) != 1)
            throw new IllegalStateException("Admin account unavailable");
        return true;
    }
}
