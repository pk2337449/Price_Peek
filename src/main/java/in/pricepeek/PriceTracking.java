package in.pricepeek;

import jakarta.servlet.http.HttpSession;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/tracking")
class PriceTracking {
    private final JdbcTemplate db;
    private final Accounts accounts;

    PriceTracking(JdbcTemplate db, Accounts accounts) {
        this.db=db;
        this.accounts=accounts;
    }

    record Point(long checked, long paise, String store) {}
    record Target(String model,String variant,Long target) {}
    record Alert(String model,String variant,long target,Point latest) {}

    private String owner(HttpSession session) {
        String email=accounts.profile(session).email();
        if(email.isBlank()) throw new ResponseStatusException(UNAUTHORIZED);
        return email;
    }

    // One minimum per search and variant, including additional store pages.
    @org.springframework.transaction.annotation.Transactional
    public void recordPrices(String batch,LivePrices.Comparison result) {

        for(var offer:result.offers()) {
            if(offer.confirmStock() || offer.total()==null) continue;
            long paise=offer.total().movePointRight(2).setScale(0,java.math.RoundingMode.HALF_UP).longValueExact();
            if(paise<=0) continue;
            db.update("""
                INSERT INTO live_history(model,variant,batch,checked,paise,store) VALUES(?,?,?,?,?,?)
                ON CONFLICT(model,variant,batch) DO UPDATE SET
                    checked=excluded.checked,paise=excluded.paise,store=excluded.store
                WHERE excluded.paise < live_history.paise
                """,result.title(),offer.variant(),batch,result.checked().toEpochMilli(),paise,offer.store());
            db.update("""
                INSERT INTO compared_stores(observation,store,paise)
                SELECT id,?,? FROM live_history WHERE model=? AND variant=? AND batch=?
                ON CONFLICT(observation,store) DO UPDATE SET paise=min(paise,excluded.paise)
                """,offer.store(),paise,result.title(),offer.variant(),batch);
        }
    }

    @GetMapping("/history")
    List<Point> history(@RequestParam String model,@RequestParam String variant,HttpSession session) {
        owner(session);
        return db.query("""
            SELECT checked,paise,store FROM live_history WHERE model=? AND variant=?
            ORDER BY checked DESC,id DESC LIMIT 30
            """,(rs,i)->new Point(rs.getLong(1),rs.getLong(2),rs.getString(3)),model,variant);
    }

    @GetMapping("/alerts")
    List<Alert> alerts(HttpSession session) {
        return db.query("""
            SELECT a.model,a.variant,a.target,h.checked,h.paise,h.store FROM price_alerts a
            JOIN live_history h ON h.id=(SELECT id FROM live_history
                WHERE model=a.model AND variant=a.variant ORDER BY checked DESC,id DESC LIMIT 1)
            WHERE a.username=? ORDER BY (h.paise<=a.target) DESC,h.checked DESC
            """,(rs,i)->new Alert(rs.getString(1),rs.getString(2),rs.getLong(3),
                new Point(rs.getLong(4),rs.getLong(5),rs.getString(6))),owner(session));
    }

    @PutMapping(value="/alerts",consumes="application/json")
    void set(@RequestBody Target data,HttpSession session) {
        String email=owner(session);
        if(data.model()==null || data.variant()==null) throw new ResponseStatusException(BAD_REQUEST);
        if(data.target()==null) {
            db.update("DELETE FROM price_alerts WHERE username=? AND model=? AND variant=?",email,data.model(),data.variant());
            return;
        }
        if(data.target()<1 || data.target()>99999999999L) throw new ResponseStatusException(BAD_REQUEST);
        if(db.update("""
            INSERT INTO price_alerts(username,model,variant,target)
            SELECT ?,model,variant,? FROM live_history WHERE model=? AND variant=? LIMIT 1
            ON CONFLICT(username,model,variant) DO UPDATE SET target=excluded.target
            """,email,data.target(),data.model(),data.variant())==0) throw new ResponseStatusException(NOT_FOUND);
    }

    record Wish(long id,String model,String variant,String query,Point latest) {}
    record WishChange(String model,String variant,String query,Boolean saved) {}

    @GetMapping("/wishlist")
    List<Wish> wishlist(HttpSession session) {
        return db.query("""
            SELECT w.id,w.model,w.variant,w.query,h.checked,h.paise,h.store FROM wishlist w
            LEFT JOIN live_history h ON h.id=(SELECT id FROM live_history
                WHERE model=w.model AND variant=w.variant ORDER BY checked DESC,id DESC LIMIT 1)
            WHERE w.username=? ORDER BY w.id DESC
            """,(rs,i)->new Wish(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),
                rs.getObject(5)==null ? null : new Point(rs.getLong(5),rs.getLong(6),rs.getString(7))),owner(session));
    }

    @PutMapping(value="/wishlist",consumes="application/json")
    void changeWish(@RequestBody WishChange item,HttpSession session) {
        String email=owner(session);
        if(item.model()==null || item.model().isBlank() || item.model().length()>1024 ||
                item.variant()==null || item.variant().length()>512 || item.saved()==null)
            throw new ResponseStatusException(BAD_REQUEST);
        if(!item.saved()){
            db.update("DELETE FROM wishlist WHERE username=? AND model=? AND variant=?",email,item.model(),item.variant());
            return;
        }
        if(item.query()==null || item.query().isBlank() || item.query().length()>160)
            throw new ResponseStatusException(BAD_REQUEST);
        db.update("""
            INSERT INTO wishlist(username,model,variant,query) VALUES(?,?,?,?)
            ON CONFLICT(username,model,variant) DO UPDATE SET query=excluded.query
            """,email,item.model(),item.variant(),item.query().strip());
    }

    record Recent(long id,String query,long searched) {}

    @org.springframework.transaction.annotation.Transactional
    public void rememberSearch(String query,HttpSession session) {
        String email=owner(session);
        String text=query.strip().replaceAll("\\s+"," ");
        String key=text.toLowerCase(Locale.ROOT);
        db.update("""
            INSERT INTO search_counts(day,term,searches) VALUES(date('now','+330 minutes'),?,1)
            ON CONFLICT(day,term) DO UPDATE SET searches=searches+1
            """,key);
        db.update("DELETE FROM recent_searches WHERE username=? AND search_key=?",email,key);
        db.update("INSERT INTO recent_searches(username,query,search_key,searched) VALUES(?,?,?,?)",
                email,text,key,System.currentTimeMillis());
        db.update("""
            DELETE FROM recent_searches WHERE username=? AND id NOT IN
            (SELECT id FROM recent_searches WHERE username=? ORDER BY id DESC LIMIT 20)
            """,email,email);
    }

    @GetMapping("/recent")
    List<Recent> recent(HttpSession session) {
        return db.query("SELECT id,query,searched FROM recent_searches WHERE username=? ORDER BY id DESC",
            (rs,i)->new Recent(rs.getLong(1),rs.getString(2),rs.getLong(3)),owner(session));
    }

    @DeleteMapping("/recent/{id}")
    void forget(@PathVariable long id,HttpSession session) {
        db.update("DELETE FROM recent_searches WHERE username=? AND id=?",owner(session),id);
    }

    @DeleteMapping("/recent")
    void clearRecent(HttpSession session) {
        db.update("DELETE FROM recent_searches WHERE username=?",owner(session));
    }
}
