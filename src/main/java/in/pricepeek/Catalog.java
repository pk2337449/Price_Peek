package in.pricepeek;

import jakarta.servlet.http.HttpSession;
import java.io.*;
import java.net.URI;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
class Catalog {
    private final JdbcTemplate db;
    private final Accounts accounts;

    Catalog(JdbcTemplate db, Accounts accounts) {
        this.db = db;
        this.accounts = accounts;
    }

    private void authorize(HttpSession session) {
        if (!accounts.profile(session).admin()) throw new ResponseStatusException(FORBIDDEN);
    }

    @GetMapping("/catalog")
    Map<String, Object> catalog() {
        return Map.of("categories", db.queryForList("SELECT * FROM categories ORDER BY id"),
                      "stores", db.queryForList("SELECT * FROM stores ORDER BY rowid"));
    }

    @GetMapping(value="/pictures/{id}", produces="image/png")
    byte[] picture(@PathVariable int id) {
        var rows = db.queryForList("SELECT image FROM pictures WHERE product_id=?",byte[].class,id);
        if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        return rows.get(0);
    }

    @GetMapping("/admin/analytics")
    Map<String,Object> analytics(HttpSession session) {
        authorize(session);
        return Map.of(
            "accounts",db.queryForObject("SELECT count(*) FROM accounts",Long.class),
            "alerts",db.queryForObject("""
                SELECT count(*) FROM price_alerts WHERE username NOT IN (SELECT username FROM suspended)
                """,Long.class),
            "reviews",db.queryForObject("SELECT count(*) FROM reviews",Long.class),
            "daily",db.queryForList("""
                SELECT day AS label,sum(searches) AS n FROM search_counts
                WHERE day>=date('now','+330 minutes','-29 days') GROUP BY day ORDER BY day
                """),
            "monthly",db.queryForList("""
                SELECT substr(day,1,7) AS label,sum(searches) AS n FROM search_counts
                WHERE day>=date('now','+330 minutes','start of month','-11 months')
                GROUP BY label ORDER BY label
                """),
            "terms",db.queryForList("""
                SELECT term AS label,sum(searches) AS n FROM search_counts
                GROUP BY term ORDER BY n DESC,term LIMIT 10
                """),
            "stores",db.queryForList("""
                WITH eligible AS (
                    SELECT observation,min(paise) AS best FROM compared_stores
                    GROUP BY observation HAVING count(*)>=2
                )
                SELECT store AS label,count(*) AS n FROM compared_stores JOIN eligible USING(observation)
                WHERE paise=best GROUP BY store ORDER BY n DESC,store
                """));
    }

    @GetMapping("/admin/users")
    List<Map<String,Object>> users(HttpSession session) {
        authorize(session);
        return db.queryForList("""
            SELECT username,admin,username IN (SELECT username FROM suspended) AS paused
            FROM accounts ORDER BY admin DESC,username
            """);
    }

    @GetMapping("/admin/history/{id}")
    List<Map<String,Object>> history(@PathVariable int id,HttpSession session) {
        authorize(session);
        return db.queryForList("SELECT store,price,recorded FROM history WHERE product_id=? ORDER BY id DESC",id);
    }

    record Edit(int id,String name,String url,boolean paused) {}

    private String label(String value,int limit) {
        if (value==null || value.isBlank() || value.length()>limit || value.matches("(?s).*[<>].*"))
            throw new ResponseStatusException(BAD_REQUEST);
        return value.strip();
    }

    @PostMapping(value="/admin/{action}", consumes="application/json")
    @Transactional
    public void edit(@PathVariable String action,@RequestBody Edit e,HttpSession session) {
        authorize(session);
        int id=e.id();
        int changed=switch(action) {
            case "category" -> id==0
                ? db.update("INSERT OR IGNORE INTO categories(name) VALUES(?)",label(e.name(),35))
                : db.update("UPDATE OR IGNORE categories SET name=? WHERE id=?",label(e.name(),35),id);
            case "remove-category" -> db.update("DELETE FROM categories WHERE id=? AND NOT EXISTS(SELECT 1 FROM products WHERE category=?)",id,id);
            case "store" -> {
                try {
                    URI u=URI.create(label(e.url(),450));
                    if (!"https".equals(u.getScheme()) || u.getHost()==null || u.getUserInfo()!=null)
                        throw new IllegalArgumentException();
                } catch(IllegalArgumentException ex) { throw new ResponseStatusException(BAD_REQUEST); }
                yield db.update("INSERT OR IGNORE INTO stores VALUES(?,?)",label(e.name(),40),e.url().strip());
            }
            case "user" -> {
                if (e.paused()) yield db.update("INSERT OR IGNORE INTO suspended SELECT username FROM accounts WHERE admin=0 AND username=?",e.name());
                yield db.update("DELETE FROM suspended WHERE username=?",e.name());
            }
            case "delete" -> {
                db.update("DELETE FROM offers WHERE product_id=?",id);
                db.update("DELETE FROM history WHERE product_id=?",id);
                db.update("DELETE FROM pictures WHERE product_id=?",id);
                yield db.update("DELETE FROM products WHERE id=?",id);
            }
            default -> throw new ResponseStatusException(NOT_FOUND);
        };
        if (changed!=1) throw new ResponseStatusException(CONFLICT);
    }

    @PostMapping(value="/admin/product", consumes="multipart/form-data", headers="X-PricePeek=1")
    @Transactional
    public void product(@RequestParam int id,@RequestParam String name,@RequestParam String description,
                        @RequestParam int category,@RequestParam String store,@RequestParam int price,
                        @RequestParam(required=false) MultipartFile image,HttpSession session) {
        authorize(session);
        if (db.queryForObject("SELECT count(*) FROM categories WHERE id=?",Integer.class,category)!=1)
            throw new ResponseStatusException(BAD_REQUEST);
        name=label(name,90);
        description=label(description,150);
        if (id==0) {
            if (image==null || image.isEmpty()) throw new ResponseStatusException(BAD_REQUEST);
            id=db.queryForObject("SELECT next_id FROM catalog_state",Integer.class);
            db.update("UPDATE catalog_state SET next_id=next_id+1");
            db.update("INSERT INTO products VALUES(?,?,?,?,?)",id,name,category,description,-id);
        } else if (db.update("UPDATE products SET name=?,category=?,description=? WHERE id=?",name,category,description,id)!=1)
            throw new ResponseStatusException(NOT_FOUND);
        if (image!=null && !image.isEmpty())
            db.update("INSERT OR REPLACE INTO pictures VALUES(?,?)",id,png(image));
        accounts.update(new Accounts.Change(id,store,price),session);
    }

    private byte[] png(MultipartFile image) {
        try(var stream=ImageIO.createImageInputStream(image.getInputStream())) {
            var readers=ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException();
            var reader=readers.next();
            try {
                reader.setInput(stream);
                if (!Set.of("png","jpeg").contains(reader.getFormatName().toLowerCase(Locale.ROOT))
                        || (long)reader.getWidth(0)*reader.getHeight(0)>12000000) throw new IOException();
                var out=new ByteArrayOutputStream();
                ImageIO.write(reader.read(0),"png",out);
                return out.toByteArray();
            } finally { reader.dispose(); }
        } catch(IOException ex) { throw new ResponseStatusException(BAD_REQUEST); }
    }
}
