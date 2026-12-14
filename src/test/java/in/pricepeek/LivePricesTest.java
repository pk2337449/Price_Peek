package in.pricepeek;

import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class LivePricesTest {
    private final ObjectMapper mapper=new ObjectMapper();

    @Test void approvedStoreRequiresMatchingSellerAndWebsite() {
        assertEquals("OnePlus",Retailers.match("OnePlus Official Store","https://www.oneplus.in/buds","OnePlus Nord Buds 3"));
        assertEquals("JioMart",Retailers.match("JioMart Electronics","https://www.jiomart.com/a","Earbuds"));
        assertNull(Retailers.match("Croma","https://dailydeals365.in/a","Earbuds"));
        assertNull(Retailers.match("Other seller","https://www.croma.com/a","Earbuds"));
        assertNull(Retailers.match("OnePlus","https://www.oneplus.in/a","Samsung Galaxy"));
        assertNull(Retailers.match("Flipkart","https://www.flipkart.com.example.org/a","Earbuds"));
    }

    @Test void earbudDriverDiameterDoesNotSplitWhiteOffers() throws Exception {
        var row=mapper.readTree("""
          {"name":"Vijay Sales","title":"OnePlus Nord Buds 3 12.4mm driver White",
           "link":"https://www.vijaysales.com/buds","price":"₹2799","extracted_price":2799}
          """);
        assertEquals("white",LivePrices.parse(row,"OnePlus Nord Buds 3","oneplus nord bud 3").variant());
    }

    @Test void separatesShoeSizesAndColours() throws Exception {
        var row=mapper.readTree("""
          {"name":"Myntra","title":"Runner Shoes Teal UK 8","link":"https://www.myntra.com/shoes",
           "price":"₹1999","extracted_price":1999}
          """);
        assertEquals("teal · uk 8",LivePrices.parse(row,"Runner Shoes","Runner Shoes").variant());
        assertNull(LivePrices.parse(row,"Runner Shoes","Runner Shoes UK 9"));
        assertNull(LivePrices.parse(row,"Runner Shoes","Runner Shoes White"));
    }

    @Test void nordBudsAreDistinctFromBudsPro() throws Exception {
        String query="oneplus nord bud 3 pro";
        String model="OnePlus Nord Buds 3 Pro";
        assertEquals(model,ProductModel.canonical("OnePlus Buds Nord 3 Pro"));
        assertEquals(model,ProductModel.canonical("OnePlus Nord Buds 3 Pro TWS Earbuds with Active Noise Cancellation"));
        assertTrue(ProductModel.matches(query,"OnePlus Buds Nord 3 Pro"));
        assertTrue(ProductModel.matches(query,"OnePlus Nord TWS Earbuds 3 Pro"));
        for (String other : new String[]{"OnePlus Buds Pro 3", "OnePlus Buds 3 Pro",
                "OnePlus Nord Buds 3", "OnePlus Nord Buds 3 Pro Case Cover", "OnePlus Nord Buds 2 Pro"})
            assertFalse(ProductModel.matches(query,other));
        var row=mapper.readTree("""
          {"name":"Flipkart","title":"OnePlus Nord Buds 3 Pro","link":"https://www.flipkart.com/buds",
           "colour":"Soft Jade","price":"₹2840","extracted_price":2840}
          """);
        assertEquals("jade · pro",LivePrices.parse(row,model,query).variant());
        ((com.fasterxml.jackson.databind.node.ObjectNode)row).remove("colour");
        assertEquals("pro",LivePrices.parse(row,model,query).variant());
        ((com.fasterxml.jackson.databind.node.ObjectNode)row).put("title","OnePlus Buds Pro 3");
        assertNull(LivePrices.parse(row,model,query));
    }

    @Test void matchesPhoneModelWithoutAccessories() {
        assertEquals("iPhone 15",LivePrices.normalize("iphon 15"));
        assertTrue(LivePrices.samePhone("iphon 15","Apple iPhone 15 128GB Black"));
        assertFalse(LivePrices.samePhone("iphon 15","iPhone 15 Pro Max"));
        assertFalse(LivePrices.samePhone("iphon 15","iPhone 15 Plus"));
        assertFalse(LivePrices.samePhone("iphon 15","Apple iPhone 15 case"));
        assertFalse(LivePrices.samePhone("iphon 15","iPhone 14"));
    }

    @Test void additionalStoresAreOptInAndCached() throws Exception {
        var search=mapper.readTree("""
        {"shopping_results":[{"title":"OnePlus Nord Buds 3 Pro","immersive_product_page_token":"first"},
          {"title":"OnePlus Buds Pro 3","immersive_product_page_token":"wrong"}]}
        """);
        var first=mapper.readTree("""
        {"product_results":{"stores_next_page_token":"next","stores":[
          {"name":"Flipkart","title":"OnePlus Nord Buds 3 Pro Black","link":"https://flipkart.com/buds","price":"₹2840","extracted_price":2840}]}}
        """);
        var next=mapper.readTree("""
        {"product_results":{"stores":[
          {"name":"Amazon","title":"OnePlus Buds Pro 3","link":"https://amazon.in/buds","price":"₹10999","extracted_price":10999},
          {"name":"Croma","title":"OnePlus Nord Buds 3 Pro Black","link":"https://croma.com/buds","price":"₹2750","extracted_price":2750}]}}
        """);
        var provider=new ShoppingProvider(mapper){
            int calls;
            @Override JsonNode fetchPage(String engine,String param,String value,String cursor){
                calls++;
                return engine.equals("google_shopping")?search:cursor.equals("next")?next:first;
            }
        };
        var service=new LivePrices(provider);
        var choices=service.search(Map.of("query","oneplus nord bud 3 pro"));
        assertEquals(1,choices.size());
        String id=choices.get(0).id();
        assertTrue(service.compare(id).moreStores());
        assertEquals(2,provider.calls);
        var combined=service.moreStores(id,2);
        assertFalse(combined.moreStores());
        assertEquals(2,combined.offers().size());
        assertEquals("Croma",combined.offers().get(0).store());
        assertSame(combined,service.moreStores(id,2));
        assertEquals(3,provider.calls);
    }

    @Test void comparesSelectedListingOnly() throws Exception {
        var search=mapper.readTree("""
          {"shopping_results":[{"title":"Phone 15 Pro","immersive_product_page_token":"pro-token"},
                               {"title":"Phone 15","immersive_product_page_token":"test-token"},
                               {"title":"Phone 14"}]}
          """);
        var product=mapper.readTree("""
          {"product_results":{"title":"Phone 15 128 GB Black","stores":[
            {"name":"93mobiles","title":"Phone 15 128GB black","link":"https://93mobiles.com/item","price":"₹100","extracted_price":100,"shipping":"Free"},
            {"name":"Amazon.in","title":"Phone 15 128GB black","link":"https://www.amazon.in/a","price":"₹900","extracted_price":900,"shipping_extracted":150},
            {"name":"Flipkart","title":"Phone 15 128GB black","link":"https://www.flipkart.com/b","price":"₹950","extracted_price":950,"shipping":"Free","discount":"5% off"},
            {"name":"Myntra","title":"Phone 15 128GB black","link":"https://www.myntra.com/c","price":"₹800","extracted_price":800},
            {"name":"Croma","title":"ReFab Phone 15 128GB black","link":"https://www.croma.com/re","price":"₹100","extracted_price":100},
            {"name":"Croma","title":"Phone 15 128GB black (EMI: 500 / mon)","link":"https://www.croma.com/emi","price":"₹500","extracted_price":500},
            {"name":"Croma","title":"Phone 14 128GB black","link":"https://www.croma.com/x","price":"₹100","extracted_price":100},
            {"name":"Croma","title":"Phone 15 256GB black","link":"https://www.croma.com/d","price":"₹700","extracted_price":700},
            {"name":"Croma","title":"Phone 15 128GB red","link":"https://www.croma.com/e","price":"₹600","extracted_price":600},
            {"name":"Croma","title":"Phone 15 128GB black","link":"https://www.croma.com/f","price":"$5","extracted_price":5},
            {"name":"Croma","title":"Phone 15 128GB black","link":"https://www.croma.com/g","price":"₹910","extracted_price":910,"extracted_total":975}
          ]}}
          """);
        var provider=new ShoppingProvider(mapper) {
            int calls;
            @Override JsonNode fetch(String engine,String param,String value) {
                calls++;
                if(engine.equals("google_shopping"))return search;
                assertEquals("test-token",value);
                return product;
            }
        };
        var service=new LivePrices(provider);
        var list=service.search(Map.of("query","Phone 15 128GB Black"));
        assertEquals(2,list.size());
        var result=service.compare(list.get(0).id());
        var offers=result.offers();
        assertEquals(4,offers.size());
        assertEquals("Flipkart",offers.get(0).store());
        assertEquals(BigDecimal.valueOf(950),offers.get(0).total());
        assertEquals(BigDecimal.valueOf(975),offers.get(1).total());
        assertEquals(BigDecimal.valueOf(1050),offers.get(2).total());
        assertNull(offers.get(3).total());
        assertSame(result,service.compare(list.get(0).id()));
        assertEquals(list,service.search(Map.of("query","phone 15  128gb black")));
        assertEquals(2,provider.calls);
        assertThrows(ResponseStatusException.class,()->service.compare("expired"));
    }
    @Test void onePlusPhoneSearchKeepsExactModelsAcrossPages() throws Exception {
        assertTrue(ProductModel.matches("oneplus 13r","One Plus 13 R 5G"));
        assertTrue(ProductModel.matches("oneplus 13r cover","Jkobi Case for OnePlus 13R"));
        assertFalse(ProductModel.matches("oneplus 13","OnePlus 13R"));
        var search=mapper.readTree("""
            {"shopping_results":[
             {"title":"Jkobi Back Case Cover for OnePlus 13R 5G","immersive_product_page_token":"case"},
             {"title":"OnePlus 15R 5g","immersive_product_page_token":"other"},
             {"title":"OnePlus 13R 5G","immersive_product_page_token":"phone"}]}
            """);
        var first=mapper.readTree("""
            {"product_results":{"stores_next_page_token":"next","stores":[
             {"name":"Amazon","title":"OnePlus 13R case","link":"https://amazon.in/case","price":"₹255","extracted_price":255},
             {"name":"Amazon","title":"OnePlus 13R Nebula Noir 12+256GB","link":"https://amazon.in/phone","price":"₹40000","extracted_price":40000}]}}
            """);
        var next=mapper.readTree("""
            {"product_results":{"title":"OnePlus 15R","stores":[]}}
            """);
        var service=new LivePrices(new ShoppingProvider(mapper){
            @Override JsonNode fetchPage(String engine,String param,String value,String cursor){
                return engine.equals("google_shopping")?search:cursor.equals("next")?next:first;
            }
        });
        var choices=service.search(Map.of("query","oneplus 13r"));
        assertEquals(1,choices.size());
        String id=choices.get(0).id();
        var result=service.compare(id);
        assertEquals(1,result.offers().size());
        assertTrue(result.offers().get(0).variant().toLowerCase().contains("nebula noir"));
        assertTrue(result.offers().get(0).variant().contains("12gb"));
        assertEquals(result.offers(),service.moreStores(id,2).offers());
    }
    @Test void matchesFamiliesAndGroupsRetailerTitles() {
        assertTrue(ProductModel.matchesQuery("Samsung S24","Samsung Galaxy S24 5G Black"));
        assertFalse(ProductModel.matchesQuery("Samsung S24","Samsung Galaxy S24 Ultra"));
        assertFalse(ProductModel.matchesQuery("Samsung S24","Galaxy S24+"));
        assertFalse(ProductModel.matchesQuery("Pixel 9","Google Pixel 9a"));
        assertFalse(ProductModel.matchesQuery("Pixel 9 Pro","Google Pixel 9 Pro XL"));
        assertFalse(ProductModel.matchesQuery("Redmi Note 13","Redmi Note 13 Cover"));
        assertFalse(ProductModel.matchesQuery("Sony WH-1000XM5","Sony WH-1000XM4"));
        assertEquals(ProductModel.canonical("Samsung S24 128GB"),ProductModel.canonical("Galaxy S24 Black 5G"));
        assertEquals(ProductModel.canonical("Runner Shoes Black UK 9"),ProductModel.canonical("Runner Shoes UK 8 White"));
    }

    @Test void separatesRamFromStorageAcrossFormats() throws Exception {
        var row=mapper.readTree("""
          {"name":"Amazon","title":"Samsung Galaxy S24 Black 12GB RAM 256GB Storage","link":"https://amazon.in/phone",
           "price":"₹40000","extracted_price":40000,"shipping":"Free"}
          """);
        assertEquals("12gb ram · 256gb · black",LivePrices.parse(row,"Samsung S24","Samsung S24 12+256GB").variant());
        assertNull(LivePrices.parse(row,"Samsung S24","Samsung S24 8+256GB"));
    }
    @Test void freshSearchRetrievesUpdatedStorePrice() throws Exception {
        var search=mapper.readTree("""
            {"shopping_results":[{"title":"OnePlus 13R 5G","immersive_product_page_token":"phone"}]}
            """);
        var product=mapper.readTree("""
            {"product_results":{"stores":[{"name":"Zepto","title":"OnePlus 13R |12GB | 256GB | Nebula Noir",
            "link":"https://www.zepto.com/phone","price":"₹33,999","extracted_price":33999,"shipping":"Free"}]}}
            """);
        var provider=new ShoppingProvider(mapper){
            @Override JsonNode fetch(String engine,String param,String value){
                return engine.equals("google_shopping")?search:product;
            }
        };
        var service=new LivePrices(provider);
        var request=Map.of("query","OnePlus 13R 12+256GB","fresh","true");
        var first=service.compare(service.search(request).get(0).id()).offers().get(0);
        assertEquals("12gb ram · 256gb · nebula noir",first.variant());
        assertEquals(BigDecimal.valueOf(33999),first.total());
        var row=(com.fasterxml.jackson.databind.node.ObjectNode)product.at("/product_results/stores/0");
        row.put("price","₹32,999").put("extracted_price",32999).put("shipping","+ ₹40").put("extracted_shipping",40);
        var next=service.compare(service.search(request).get(0).id()).offers().get(0);
        assertEquals(BigDecimal.valueOf(32999),next.price());
        assertEquals(BigDecimal.valueOf(33039),next.total());
        row.put("price","₹2,999/month");
        assertNull(LivePrices.parse(row,"OnePlus 13R","oneplus 13r"));
    }
    @Test void excludesInstallmentsAndUnrequestedRefurbishedPhones() throws Exception {
        var search=mapper.readTree("""
            {"shopping_results":[
             {"title":"OnePlus 13R 5G Refurbished (EMI: ₹3895 / mon)","immersive_product_page_token":"emi"},
             {"title":"OnePlus 13R Refurbished","immersive_product_page_token":"used"},
             {"title":"OnePlus 13R 5G","immersive_product_page_token":"new"}]}
            """);
        var service=new LivePrices(new ShoppingProvider(mapper){
            @Override JsonNode fetch(String engine,String param,String value){return search;}
        });
        var choices=service.search(Map.of("query","oneplus 13r"));
        assertEquals(1,choices.size());
        assertEquals("OnePlus 13R 5G",choices.get(0).title());
        assertTrue(service.search(Map.of("query","oneplus 13r refurbished")).stream()
                .anyMatch(choice->choice.title().equals("OnePlus 13R Refurbished")));
    }

    @Test void motoVariantsStaySeparate() {
        assertEquals("Moto G37 Power",ProductModel.canonical("Motorola Moto G37 Power 5G 8GB 128GB Blue"));
        assertEquals("Moto G37 Power",ProductModel.canonical("Motorola G37 Power Black"));
        assertTrue(ProductModel.matchesQuery("moto g37","Motorola G37 Power 5G"));
        assertFalse(ProductModel.matches("Moto G37","Moto G37 Power"));
        assertFalse(ProductModel.matchesQuery("Moto G37","Case for Moto G37"));
        assertFalse(ProductModel.matchesQuery("Moto G37","Moto G35"));
    }

    @Test void targetedSearchIsCachedAndReportsRejectedStores() throws Exception {
        var shopping=mapper.readTree("""
          {"shopping_results":[
          {"source":"Flipkart","title":"Moto G37","immersive_product_page_token":"other"},
          {"source":"Amazon.in","title":"Motorola G37","immersive_product_page_token":"same"},
          {"source":"Amazon","title":"Moto G37","immersive_product_page_token":"same"}]}
          """);
        var product=mapper.readTree("""
          {"product_results":{"title":"Moto G37","stores":[
          {"name":"Amazon","title":"Moto G37 128GB","price":"₹12000","link":"https://amazon.in/a"},
          {"name":"Croma","title":"Moto G37 128GB","in_stock":false},
          {"name":"Myntra","title":"Moto G37 64GB"}]}}
          """);
        var provider=new ShoppingProvider(mapper){
            int calls;
            @Override JsonNode fetchPage(String engine,String param,String value,String cursor){
                calls++;
                if(engine.equals("google_shopping")){
                    assertEquals("Moto G37 128GB Amazon",value);
                    return shopping;
                }
                assertEquals("same",value);
                return product;
            }
        };
        var service=new LivePrices(provider);
        var request=Map.of("query","Moto G37 128GB","store","Amazon");
        var choices=service.search(request);
        assertEquals(1,choices.size());
        assertEquals(choices,service.search(request));
        var result=service.compare(choices.get(0).id());
        assertEquals(1,result.offers().size());
        assertEquals("Out of stock",result.exclusions().get("Croma"));
        assertTrue(result.exclusions().get("Myntra").contains("Variant"));
        assertEquals(2,provider.calls);
        assertThrows(ResponseStatusException.class,()->service.search(Map.of("query","Moto","store","Unknown")));
    }
}
