package in.pricepeek;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Collection;
import java.util.List;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootApplication
@RestController
public class PricePeek {
    public static void main(String[] args) {
        if (args.length == 1 && args[0].equals("--set-admin-password")) {
            AdminPassword.prompt();
            return;
        }
        SpringApplication.run(PricePeek.class, args);
    }

    private final JdbcTemplate database;

    public PricePeek(JdbcTemplate database) {
        this.database = database;
    }

    record Offer(String store, int price) {}
    record Product(int id, String name, int c, String desc, boolean uploaded, int min, int diff, List<Offer> offers) {}

    @GetMapping("/api/products")
    public Collection<Product> products() {
        var catalog = new LinkedHashMap<Integer, Product>();
        database.query("""
            SELECT p.*, EXISTS(SELECT 1 FROM pictures WHERE product_id=p.id) AS uploaded, o.store, o.price,
                   MIN(o.price) OVER (PARTITION BY p.id) AS lowest,
                   MAX(o.price) OVER (PARTITION BY p.id) AS highest
            FROM products p JOIN offers o ON p.id = o.product_id
            ORDER BY p.display_order, o.price, o.store
            """, row -> {
            int id = row.getInt("id");
            if (!catalog.containsKey(id)) {
                int min = row.getInt("lowest");
                catalog.put(id, new Product(id, row.getString("name"), row.getInt("category"),
                        row.getString("description"), row.getBoolean("uploaded"), min, row.getInt("highest") - min, new ArrayList<>()));
            }
            catalog.get(id).offers().add(new Offer(row.getString("store"), row.getInt("price")));
        });
        return catalog.values();
    }
}
