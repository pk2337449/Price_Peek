package in.pricepeek;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.*;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
@SpringBootTest(properties="spring.datasource.url=jdbc:sqlite::memory:?foreign_keys=on")
class CatalogTest {
    @Autowired Catalog catalog;
    @Autowired PricePeek shop;
    @Autowired Accounts accounts;
    @Autowired JdbcTemplate db;

    @Test void dashboard() throws Exception {
        var admin = new MockHttpSession();
        var shopper = new MockHttpSession();
        admin.setAttribute("username","owner@gmail.com");
        shopper.setAttribute("username","shopper@gmail.com");
        db.update("INSERT INTO accounts VALUES('owner@gmail.com','unused',1),('shopper@gmail.com','unused',0)");
        assertThrows(ResponseStatusException.class,()->catalog.users(shopper));
        assertThrows(ResponseStatusException.class,()->catalog.edit("delete",new Catalog.Edit(101,null,null,false),shopper));
        assertEquals(2,catalog.users(admin).size());
        catalog.edit("user",new Catalog.Edit(0,"shopper@gmail.com",null,true),admin);
        assertEquals("",accounts.profile(shopper).email());
        catalog.edit("user",new Catalog.Edit(0,"shopper@gmail.com",null,false),admin);
        assertEquals("shopper@gmail.com",accounts.profile(shopper).email());
        catalog.edit("category",new Catalog.Edit(0,"Books",null,false),admin);
        int c=db.queryForObject("SELECT id FROM categories WHERE name='Books'",Integer.class);
        catalog.edit("category",new Catalog.Edit(c,"Books & more",null,false),admin);
        catalog.edit("store",new Catalog.Edit(0,"Test store","https://example.com/?q=",false),admin);
        var out=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(5,5,BufferedImage.TYPE_INT_RGB),"png",out);
        var file=new MockMultipartFile("image","demo.png","image/png",out.toByteArray());
        catalog.product(0,"Book","Sample",c,"Test store",200,file,admin);
        var product=shop.products().iterator().next();
        assertEquals("Book",product.name());
        int id=product.id();
        assertTrue(catalog.picture(id).length>0);
        assertThrows(ResponseStatusException.class,()->catalog.edit("remove-category",new Catalog.Edit(c,null,null,false),admin));
        catalog.product(id,"New title","Sample",c,"Test store",180,null,admin);
        accounts.update(new Accounts.Change(id,"Amazon",210),admin);
        assertEquals(30,shop.products().iterator().next().diff());
        assertEquals(3,catalog.history(id,admin).size());
        catalog.edit("delete",new Catalog.Edit(id,null,null,false),admin);
        catalog.edit("remove-category",new Catalog.Edit(c,null,null,false),admin);
        catalog.edit("delete",new Catalog.Edit(101,null,null,false),admin);
        new ResourceDatabasePopulator(new ClassPathResource("data.sql")).execute(db.getDataSource());
        assertEquals(35,shop.products().size());
        assertTrue(catalog.history(id,admin).isEmpty());
        assertEquals(1,db.queryForObject("SELECT count(*) FROM catalog_state",Integer.class));
    }
}
