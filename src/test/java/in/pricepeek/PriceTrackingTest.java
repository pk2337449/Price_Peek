package in.pricepeek;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.test.context.TestExecutionListeners(org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class)
@SpringBootTest(properties="spring.datasource.url=jdbc:sqlite::memory:")
class PriceTrackingTest {
    @Autowired PriceTracking tracker;
    @Autowired JdbcTemplate db;
    private LivePrices.Offer offer(String variant,Integer amount,boolean uncertain){
        return new LivePrices.Offer("Amazon","Phone","",BigDecimal.ONE,null,
            amount==null?null:BigDecimal.valueOf(amount),"",variant,uncertain);
    }
    private void check(String batch,long time,LivePrices.Offer... offers){
        tracker.recordPrices(batch,new LivePrices.Comparison("Phone",Instant.ofEpochMilli(time),List.of(offers),1,false));
    }
    @Test void historyAndPrivateTargets(){
        var a=new MockHttpSession();
        var b=new MockHttpSession();
        assertThrows(ResponseStatusException.class,()->tracker.alerts(a));
        db.update("INSERT INTO accounts VALUES('tracka@gmail.com','unused',0),('trackb@gmail.com','unused',0)");
        a.setAttribute("username","tracka@gmail.com");
        b.setAttribute("username","trackb@gmail.com");
        check("first",100,offer("black",1500,true),offer("blue",1800,false),offer("black",2000,false),offer("red",null,false));
        assertTrue(tracker.history("Phone","red",a).isEmpty());
        assertEquals(200000,tracker.history("Phone","black",a).get(0).paise());
        check("first",101,offer("black",1900,false));
        assertEquals(1,tracker.history("Phone","black",a).size());
        assertEquals(190000,tracker.history("Phone","black",a).get(0).paise());
        assertThrows(ResponseStatusException.class,()->tracker.set(new PriceTracking.Target("Phone","black",0L),a));
        tracker.set(new PriceTracking.Target("Phone","black",180000L),a);
        tracker.set(new PriceTracking.Target("Phone","black",175000L),a);
        assertTrue(tracker.alerts(b).isEmpty());
        assertEquals(1,tracker.alerts(a).size());
        check("second",102,offer("black",1750,false));
        var alert=tracker.alerts(a).get(0);
        assertEquals(alert.target(),alert.latest().paise());
        assertEquals(2,tracker.history("Phone","black",a).size());
        tracker.set(new PriceTracking.Target("Phone","black",null),a);
        assertTrue(tracker.alerts(a).isEmpty());
    }

    @Test void wishlistIsPrivateAndVariantSpecific(){
        var a=new MockHttpSession();
        var b=new MockHttpSession();
        var black=new PriceTracking.WishChange("Watch","black","watch",true);
        var blue=new PriceTracking.WishChange("Watch","blue","watch",true);
        assertThrows(ResponseStatusException.class,()->tracker.changeWish(black,a));
        db.update("INSERT INTO accounts VALUES('wish1@gmail.com','unused',0),('wish2@gmail.com','unused',0)");
        a.setAttribute("username","wish1@gmail.com");
        b.setAttribute("username","wish2@gmail.com");
        tracker.changeWish(black,a);
        tracker.changeWish(black,a);
        tracker.changeWish(blue,a);
        assertEquals(2,tracker.wishlist(a).size());
        assertTrue(tracker.wishlist(b).isEmpty());
        tracker.recordPrices("watch",new LivePrices.Comparison("Watch",Instant.now(),
            List.of(offer("black",500,false)),1,false));
        assertNull(tracker.wishlist(a).get(0).latest());
        assertEquals(50000,tracker.wishlist(a).get(1).latest().paise());
        var remove=new PriceTracking.WishChange("Watch","black",null,false);
        tracker.changeWish(remove,b);
        assertEquals(2,tracker.wishlist(a).size());
        tracker.changeWish(remove,a);
        assertEquals("blue",tracker.wishlist(a).get(0).variant());
        assertEquals(1,tracker.wishlist(a).size());
    }

    @Test void recentSearchesArePrivateDeduplicatedAndLimited() {
        var a=new MockHttpSession();
        var b=new MockHttpSession();
        assertThrows(ResponseStatusException.class,()->tracker.recent(a));
        db.update("INSERT INTO accounts VALUES('rec1@gmail.com','unused',0),('rec2@gmail.com','unused',0)");
        a.setAttribute("username","rec1@gmail.com");
        b.setAttribute("username","rec2@gmail.com");
        tracker.rememberSearch("OnePlus 13R",a);
        tracker.rememberSearch("iPhone 15",a);
        tracker.rememberSearch(" oneplus   13r ",a);
        var rows=tracker.recent(a);
        assertEquals(2,rows.size());
        assertEquals("oneplus 13r",rows.get(0).query());
        tracker.forget(rows.get(0).id(),b);
        assertEquals(2,tracker.recent(a).size());
        tracker.forget(rows.get(0).id(),a);
        assertEquals(1,tracker.recent(a).size());
        for(int i=1;i<=22;i++) tracker.rememberSearch("Phone "+i,b);
        assertEquals(20,tracker.recent(b).size());
        assertEquals("Phone 3",tracker.recent(b).get(19).query());
        tracker.clearRecent(b);
        assertTrue(tracker.recent(b).isEmpty());
        assertEquals("iPhone 15",tracker.recent(a).get(0).query());
    }
}
