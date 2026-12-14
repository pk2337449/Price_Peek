package in.pricepeek;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.test.context.TestExecutionListeners(org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class)
@SpringBootTest(properties="spring.datasource.url=jdbc:sqlite::memory:?foreign_keys=on&busy_timeout=2000")
class InsightsTest {
    @Autowired Reviews reviews;
    @Autowired Catalog catalog;
    @Autowired PriceTracking tracker;
    @Autowired JdbcTemplate db;
    MockHttpSession user=new MockHttpSession(),admin=new MockHttpSession();
    @BeforeEach void init(){
        db.update("INSERT OR IGNORE INTO accounts VALUES('a@gmail.com','unused',1),('u@gmail.com','unused',0)");
        user.setAttribute("username","u@gmail.com");
        admin.setAttribute("username","a@gmail.com");
    }

    @Test void ratings(){
        var row=new Reviews.Entry("Watch","black",4,"Good");
        assertThrows(ResponseStatusException.class,()->reviews.save(row,new MockHttpSession()));
        assertThrows(ResponseStatusException.class,()->reviews.save(new Reviews.Entry("Watch","black",6,""),user));
        reviews.save(row,user);
        reviews.save(new Reviews.Entry("Watch","black",5,"Edited"),user);
        reviews.delete("Watch","black",admin);
        assertEquals(1,((List<?>)reviews.list("Watch","black",user).get("rows")).size());
        assertTrue(((List<?>)reviews.list("Watch","blue",user).get("rows")).isEmpty());
        reviews.save(new Reviews.Entry("Watch","black",3,""),admin);
        assertEquals(4.0,db.queryForObject("SELECT avg(stars) FROM reviews",Double.class));
        reviews.delete("Watch","black",user);
        assertEquals(1,((List<?>)reviews.list("Watch","black",user).get("rows")).size());
    }

    LivePrices.Offer offer(String store,int price){
        var p=BigDecimal.valueOf(price);
        return new LivePrices.Offer(store,"Watch","",p,BigDecimal.ZERO,p,"","black",false);
    }
    @Test void rankings(){
        assertThrows(ResponseStatusException.class,()->catalog.analytics(user));
        tracker.rememberSearch("Watch",user);
        tracker.rememberSearch("watch",user);
        tracker.clearRecent(user);
        tracker.recordPrices("one",new LivePrices.Comparison("Watch",Instant.now(),List.of(offer("A",200)),1,true));
        assertTrue(((List<?>)catalog.analytics(admin).get("stores")).isEmpty());
        tracker.recordPrices("one",new LivePrices.Comparison("Watch",Instant.now(),List.of(offer("B",200),offer("B",200)),2,false));
        var data=catalog.analytics(admin);
        assertEquals(2,((List<?>)data.get("stores")).size());
        assertTrue(data.get("terms").toString().contains("n=2"));
        assertTrue(data.get("daily").toString().contains("n=2"));
        assertTrue(data.get("monthly").toString().contains("n=2"));
    }

    @Test void validatePrices() throws Exception{
        var row=new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
        row.put("name","Amazon").put("link","https://amazon.in/p").put("title","OnePlus 13R")
            .put("price","₹35,000").put("shipping","+ ₹40").put("extracted_total",35000);
        assertEquals(BigDecimal.valueOf(35040),LivePrices.parse(row,"OnePlus 13R","oneplus 13r").total());
        row.put("extracted_price",100);
        assertNull(LivePrices.parse(row,"OnePlus 13R","oneplus 13r"));
        row.put("extracted_price",35000).put("in_stock",false);
        assertNull(LivePrices.parse(row,"OnePlus 13R","oneplus 13r"));
        row.put("in_stock",true).put("title","OnePlus 13R Open Box");
        assertNull(LivePrices.parse(row,"OnePlus 13R","oneplus 13r"));
    }
}
