package in.pricepeek;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
class Accounts {
    private final JdbcTemplate db;
    private final Pbkdf2PasswordEncoder encoder = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();

    Accounts(JdbcTemplate db) {
        this.db = db;
    }

    record Credentials(String email, String password) {
        String normalized() {
            return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        }
    }
    record Details(String fullName, String phone, String city) {}
    record Profile(String email, boolean admin, Details details) {}
    private static final Profile GUEST = new Profile("", false, null);
    record Change(int productId, String store, int price) {}

    @GetMapping("/me")
    Profile profile(HttpSession session) {
        String name = (String) session.getAttribute("username");
        if (name == null) return GUEST;
        return db.query("""
                SELECT admin,full_name,phone,city,coalesce(version,0) AS revision FROM accounts
                LEFT JOIN reset_versions USING(username)
                LEFT JOIN profiles USING(username)
                WHERE username=? AND username NOT IN (SELECT username FROM suspended)
                """, rs -> {
            if (!rs.next()) return GUEST;
            Long revision=(Long)session.getAttribute("revision");
            if(rs.getLong("revision")!=(revision==null?0L:revision)) return GUEST;
            return new Profile(name, rs.getBoolean("admin"),
                    new Details(rs.getString("full_name"), rs.getString("phone"), rs.getString("city")));
        }, name);
    }

    @PutMapping(value="/me", consumes="application/json")
    @org.springframework.transaction.annotation.Transactional
    public void saveProfile(@RequestBody Details details, HttpSession session) {
        String owner = profile(session).email();
        if (owner.isEmpty()) throw new ResponseStatusException(UNAUTHORIZED);
        if (details.fullName() == null || details.fullName().length() > 80 ||
            details.city() == null || details.city().length() > 80 ||
            details.phone() == null || details.phone().length() > 24)
            throw new ResponseStatusException(BAD_REQUEST);
        String phone = details.phone().strip().replaceAll("[ ()-]", "");
        if (!phone.isEmpty() && !phone.matches("[+]?[0-9]{7,15}"))
            throw new ResponseStatusException(BAD_REQUEST);
        db.update("""
                INSERT INTO profiles(username,full_name,phone,city) VALUES (?,?,?,?)
                ON CONFLICT(username) DO UPDATE SET
                full_name=excluded.full_name, phone=excluded.phone, city=excluded.city
                """,owner,details.fullName().strip(),phone,details.city().strip());
    }

    static boolean validEmail(String email) {
        return email.length()<=74 && email.matches("[a-z0-9]+(?:[.][a-z0-9]+)*@gmail[.]com");
    }

    static boolean validPassword(String password) {
        return password!=null && !password.isBlank() && password.length()>=8 && password.length()<=128;
    }

    @org.springframework.transaction.annotation.Transactional
    public void replacePassword(String email,String password) {
        if(!validPassword(password)) throw new ResponseStatusException(BAD_REQUEST);
        if(db.update("UPDATE accounts SET password_hash=? WHERE username=? AND username NOT IN (SELECT username FROM suspended)",
                encoder.encode(password),email)!=1) throw new ResponseStatusException(BAD_REQUEST);
        db.update("""
            INSERT INTO reset_versions(username,version) VALUES(?,1)
            ON CONFLICT(username) DO UPDATE SET version=version+1
            """,email);
    }

    @PostMapping(value="/register", consumes="application/json")
    void register(@RequestBody Credentials user) {
        if (!validEmail(user.normalized()) || !validPassword(user.password()))
            throw new ResponseStatusException(BAD_REQUEST);
        int added = db.update("INSERT INTO accounts(username,password_hash) VALUES (?,?) ON CONFLICT(username) DO NOTHING",
                user.normalized(), encoder.encode(user.password()));
        if (added == 0) throw new ResponseStatusException(CONFLICT);
    }

    @PostMapping(value="/login", consumes="application/json")
    Profile login(@RequestBody Credentials user, HttpServletRequest request) {
        record Login(String hash,long revision) {}
        var rows=db.query("""
            SELECT password_hash,coalesce(version,0) FROM accounts LEFT JOIN reset_versions USING(username)
            WHERE username=? AND username NOT IN (SELECT username FROM suspended)
            """,(rs,i)->new Login(rs.getString(1),rs.getLong(2)),user.normalized());
        if (rows.isEmpty() || user.password()==null || user.password().length()>128
                || !encoder.matches(user.password(), rows.get(0).hash()))
            throw new ResponseStatusException(UNAUTHORIZED);
        request.getSession().invalidate();
        var session = request.getSession(true);
        session.setAttribute("username", user.normalized());
        session.setAttribute("revision", rows.get(0).revision());
        return profile(session);
    }

    @PostMapping(value="/logout", headers="X-PricePeek=1")
    void logout(HttpSession session) {
        session.invalidate();
    }

    @PutMapping(value="/offers", consumes="application/json")
    @org.springframework.transaction.annotation.Transactional
    public void update(@RequestBody Change change, HttpSession session) {
        if (!profile(session).admin()) throw new ResponseStatusException(FORBIDDEN);
        if (change.price() < 1) throw new ResponseStatusException(BAD_REQUEST);
        if (db.update("""
                INSERT INTO offers(product_id,store,price)
                SELECT p.id,s.name,? FROM products p, stores s WHERE p.id=? AND s.name=?
                ON CONFLICT(product_id,store) DO UPDATE SET price=excluded.price
                """,
                change.price(), change.productId(), change.store()) == 0)
            throw new ResponseStatusException(NOT_FOUND);
        db.update("""
                INSERT INTO history(product_id,store,price)
                SELECT ?,name,? FROM stores WHERE name=? AND ? IS NOT
                  (SELECT price FROM history WHERE product_id=? AND store=stores.name ORDER BY id DESC LIMIT 1)
                """,change.productId(), change.price(),change.store(),change.price(),change.productId());
    }

    @jakarta.annotation.PostConstruct
    void configureAdmin() {
        initializeAdmin(System.getenv("PRICEPEEK_ADMIN_EMAIL"), System.getenv("PRICEPEEK_ADMIN_PASSWORD"));
    }

    void initializeAdmin(String email, String password) {
        if (email == null && password == null) return;
        String name = new Credentials(email, password).normalized();
        if (!validEmail(name) || !validPassword(password) || !password.equals(password.strip()))
            throw new IllegalStateException("Check PRICEPEEK_ADMIN_EMAIL and PRICEPEEK_ADMIN_PASSWORD");
        // Never grant privileges to a pre-existing shopper or overwrite a password reset.
        db.update("""
            INSERT INTO accounts(username,password_hash,admin) VALUES(?,?,1)
            ON CONFLICT(username) DO NOTHING
            """, name, encoder.encode(password));
        if (!Boolean.TRUE.equals(db.queryForObject("SELECT admin FROM accounts WHERE username=?", Boolean.class, name)))
            throw new IllegalStateException("Configured admin address belongs to a shopper");
    }
}
