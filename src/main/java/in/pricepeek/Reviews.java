package in.pricepeek;

import jakarta.servlet.http.HttpSession;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/reviews")
class Reviews {
    private final Accounts accounts;
    private final JdbcTemplate db;

    Reviews(Accounts accounts,JdbcTemplate db){
        this.accounts=accounts;
        this.db=db;
    }

    record Entry(String model,String variant,int stars,String comment){}
    record Row(int stars,String comment,long updated,boolean mine){}

    private String owner(HttpSession session){
        var email=accounts.profile(session).email();
        if(email.isEmpty())throw new ResponseStatusException(UNAUTHORIZED);
        return email;
    }

    @GetMapping
    Map<String,Object> list(@RequestParam String model,@RequestParam String variant,HttpSession session){
        var email=owner(session);
        return Map.of("stats",db.queryForMap("""
            SELECT count(*) AS n,round(avg(stars),1) AS rating FROM reviews
            WHERE model=? AND variant=? AND username NOT IN (SELECT username FROM suspended)
            """,model,variant),"rows",db.query("""
            SELECT stars,comment,updated,username=? AS mine FROM reviews
            WHERE model=? AND variant=? AND username NOT IN (SELECT username FROM suspended)
            ORDER BY mine DESC,updated DESC LIMIT 30
            """,(rs,i)->new Row(rs.getInt(1),rs.getString(2),rs.getLong(3),rs.getBoolean(4)),email,model,variant));
    }

    @PutMapping(consumes="application/json")
    void save(@RequestBody Entry entry,HttpSession session){
        var email=owner(session);
        if(entry.model()==null || entry.model().isBlank() || entry.model().length()>1024 ||
           entry.variant()==null || entry.variant().length()>512 || entry.comment()==null ||
           entry.comment().length()>600 || entry.stars()<1 || entry.stars()>5)
            throw new ResponseStatusException(BAD_REQUEST);
        db.update("""
            INSERT INTO reviews(username,model,variant,stars,comment,updated) VALUES(?,?,?,?,?,?)
            ON CONFLICT(username,model,variant) DO UPDATE SET
            stars=excluded.stars,comment=excluded.comment,updated=excluded.updated
            """,email,entry.model(),entry.variant(),entry.stars(),entry.comment().strip(),System.currentTimeMillis());
    }

    @DeleteMapping
    void delete(@RequestParam String model,@RequestParam String variant,HttpSession session){
        db.update("DELETE FROM reviews WHERE username=? AND model=? AND variant=?",owner(session),model,variant);
    }
}
