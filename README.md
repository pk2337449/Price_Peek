# PricePeek India

[**Open the live demo**](https://pricepeek-india.onrender.com) · [Quick start](#quick-start) · [Architecture](#architecture) · [Test results](#test-results) · [Deployment guide](DEPLOYMENT.md)

PricePeek helps shoppers compare Indian retailers’ prices for the same product variant. Search for a model, select a colour or storage capacity, and see which store has the lowest estimated total. Save a search, track price changes, or follow the retailer link to check the final price.

**B.Tech project by [Pawan Kumar](https://github.com/pk2337449)** · Java 17 · Spring Boot · JDBC · SQLite · HTML, CSS and JavaScript

![PricePeek homepage with product suggestions and live search](docs/screenshots/home.png)

## Try a comparison

1. Open the demo and create a test account with a Gmail address and a unique PricePeek password. The free demo can lose saved data when the service restarts.
2. Search for `iPhone 15 128GB Black`. Select a variant to compare matching offers. Item-only prices appear separately when delivery costs are unknown.
3. Under **Store coverage**, check a retailer individually or visit its website. A missing price means PricePeek has no eligible offer in the results checked so far. The product may still be available.
4. Open the comparison button on a product card to review offers and price history. Confirm the exact model, delivery and warranty with the seller before buying.

### Example results

These screenshots use **sample listings** to demonstrate the interface. The prices and stock messages are illustrative.

![Three stores compared for a silver 128 GB iPhone 13 Pro, with the lowest estimated total highlighted](docs/screenshots/comparison.png)

![Store coverage showing prices found, a stock exclusion and an option to check another retailer](docs/screenshots/stores.png)

## Architecture

```mermaid
flowchart TD
    UI["Browser · HTML, CSS and JavaScript"] <-->|HTTPS and JSON| API["Spring Boot REST API"]
    API --> Accounts["Accounts and admin"]
    API --> Search["Live price comparison"]
    API --> Tracking["Wishlist, alerts and reviews"]
    Search <-->|Product and seller listings| Provider["SerpApi · Google Shopping and Immersive Product"]
    Search --> Match["Check retailer, model and variant"]
    Match -->|Price observations| Tracking
    Accounts <-->|JDBC| DB[("SQLite")]
    Tracking <-->|JDBC| DB
    Accounts -->|Optional recovery email| Mail["SMTP server"]
    UI -->|Open offer| Seller["Retailer website"]
```

The Java server keeps the provider key private. The browser groups eligible offers by model and variant and keeps one price per retailer. The [matching rules](src/main/java/in/pricepeek/ProductModel.java) separate editions such as Moto G37 and Moto G37 Power. Only retailers on the [approved list](src/main/java/in/pricepeek/Retailers.java) qualify.

## Test results

On 14 December 2026, **29 Java tests passed** with zero failures, errors or skips.

| Test suite | Passed |
| --- | ---: |
| Live prices and product matching | 14 |
| Accounts and access controls | 5 |
| Insights and analytics | 3 |
| Password recovery | 3 |
| Price tracking | 3 |
| Catalogue | 1 |

Run the [Java tests](src/test/java/in/pricepeek) with Maven and the English listing checks with Node.js.

```sh
mvn test
node src/test/js/listingText.test.cjs
```

A separate Chrome check with sample offers verified automatic store checks, manual retailer searches, duplicate grouping and price refresh.

## Quick start

Install JDK 17 and Maven 3.9. Configure [live prices](#live-prices-in-india) before searching. The app can start without a provider key.

```sh
git clone https://github.com/pk2337449/Price_Peek.git
cd Price_Peek
mvn package
java -jar target/pricepeek-1.0.jar
```

Open [the local website](http://127.0.0.1:8081/). Press Ctrl+C in the server terminal to stop it.

Spring Boot initializes pricepeek.db in the working directory using
src/main/resources/schema.sql and data.sql. The initial setup seeds sample data once. Subsequent starts preserve edits and deletions. Each product has one offer per store.
GET /api/products returns offers sorted by price in whole rupees.
Savings equal the highest price minus the lowest for the same product.
Visitors can browse suggestions. Comparing prices requires an active account. Login or registration resumes the pending search.

The seeded admin catalogue uses fictional prices. Live comparisons use externally sourced listings. Product photos
come from DummyJSON.

## Admin dashboard

For a new database, follow the [admin setup instructions](DEPLOYMENT.md) before registering the owner address. There is no default admin password.

Sign in to the shop with your existing admin account. Select Admin and
Open admin dashboard, or visit http://127.0.0.1:8081/admin.html after login.
The API checks admin access on every management request.

- Overview shows product counts by category and offer counts by platform.
- Products lets you add, edit or delete a product. New products need a PNG
  or JPEG up to 3 MB and 12 megapixels. Images are stored in SQLite.
  Edit the product and select another platform to add its price.
  Deleting a product permanently removes its offers, image and price history.
- Platforms accepts an HTTPS search URL prefix. The shop appends the encoded
  product name. Store links do not automatically fetch prices.
- Categories lets you add and rename categories and remove empty ones.
- Users lets you suspend or restore shopper access.
- Price history starts with the current offers at initial setup, then records
  price changes. Dates are displayed in the browser's local time.

Saved searches stay in this browser under the signed-in account. The first account to sign in imports older shared browser searches.
Keep pricepeek.db and its backups private. This demo does not verify Gmail ownership.

## Live prices in India

The live search uses SerpApi Google Shopping and Google Immersive Product.
Create a SerpApi account, then paste only your private API key into
`serpapi.key` beside pom.xml. Save the file and retry without restarting.
Alternatively, set SERPAPI_KEY before starting Java. Keep the file private
and exclude it from project submissions. It is ignored by Git and excluded
from the application JAR.

Enter a model and variant on the homepage and press Search. PricePeek automatically compares two listings per batch with up to two extra lookups when the initial results are empty. Use Compare more listings for additional products.
Search terms go to SerpApi. Each search and each uncached offer lookup uses
a provider request. Closing the detailed comparison stops automatic refresh. Detailed offers
refresh every five minutes while open and the selection expires after
30 minutes. Requests can consume your provider quota.

The app shows INR offers with HTTPS listing links for the selected product.
It filters titles for common variant labels and model numbers. This can
miss legitimate matches or include different variants. Verify exact specs,
stock, regional shipping and checkout totals. Known totals use provider
totals or item price plus known delivery and any stated tax. Advertised
discounts are shown without deducting them again. Unknown totals appear
separately. Coverage depends on the provider. Raw live listings stay in memory. Selected price observations are stored separately
and never overwrite the demo catalog or its history.

Searches and comparisons can be reused for five minutes. Refresh prices starts a new search. Up to 24 listings are available per query.
If no variant has multiple stores, the initial batch checks one more page of sellers or targets one missing retailer. The latter can use two additional provider requests.
Store coverage shows results across variants and the first recorded exclusion for a retailer without a price. Check buttons search Google Shopping with the retailer name and check one new matching listing. These searches depend on indexed listings and do not query retailer inventories directly. When the provider
returns additional store pages, Check more stores requests one extra page.
Compare more listings checks additional product listings. Both actions may
use provider credits. Matching offers are combined by model and variant,
keeping one price per retailer. Unspecified colours remain separate.

## Live price history and alerts

Sign in, search for a product and select a variant row or open its store comparison.
Price history shows the latest 30 recorded checks for that model and variant.
The graph appears after a second check. Each point represents the lowest
eligible estimated total from that search, including reported delivery.
Item-only offers and offers marked Check stock are excluded. Additional store
pages can lower the same point. The graph uses check order on its horizontal axis.

Enter a target in rupees and select **Set alert**. If the latest recorded total
is at or below your target, PricePeek shows a message on the shopping page.
Open **Account → Price alerts** to review, update or remove targets.
The message clears when a newer recorded total exceeds the target.

The app stores shared market observations in SQLite in live_history and keeps
each account's targets in price_alerts. Searches by any shopper can update the
shared history. There is no scheduled polling or email delivery. Check the
retailer's page for current stock, delivery charges and the final price.

## Wishlist

Select a variant in live results, then choose **Add to wishlist** in the comparison.
Open **Account → My wishlist** to review or remove products. Saved searches keep
search terms in the browser. Wishlist entries keep the exact model and variant in
your SQLite account. **Check live price** runs the original search and shows only
matching variants. When no exact match is available, try more listings or submit
the search again to browse other options. Removing an item leaves its alert intact.

## Recent searches

Account → Recent searches lists the 20 latest distinct queries for the signed-in
shopper, newest first. Searches are recorded after the search provider responds
successfully, even if no offers match. Repeating a query moves it to the top.
Select a query to request new prices, use Delete to remove one entry, or
confirm Clear all to erase the list. Saved searches, wishlist items and price
alerts are independent of this history.

## Appearance

Use the moon or sun button in the shop or Account header, or in the admin
sidebar. PricePeek follows the device colour scheme until you select a theme.
The choice is saved in this browser and shared across tabs for the same site.

## Password recovery

Open **Log in → Forgot password?**. Enter the registered Gmail address.
Enter the six-digit code from the email, then enter the new PricePeek password
twice and log in again. The code expires after 10 minutes, five failed attempts
or a server restart. Resending after one minute invalidates the previous code.

### Configure outgoing mail

PricePeek reads two environment variables from the Java server process.
Set PRICEPEEK_MAIL_USER to your sending Gmail address and PRICEPEEK_MAIL_PASSWORD
to an app password generated for PricePeek. See [Google's app password guide](https://support.google.com/accounts/answer/185833?hl=en)
for account eligibility and setup. Keep these values out of source files and Git.

For a local run on macOS, stop the old server first. From the project folder in zsh,
run the following after building the jar. Input at the app password prompt is hidden.

```zsh
(
  read "PRICEPEEK_MAIL_USER?Sender Gmail address: "
  read -s "PRICEPEEK_MAIL_PASSWORD?App password: "
  printf '\n'
  export PRICEPEEK_MAIL_USER PRICEPEEK_MAIL_PASSWORD
  java -jar target/pricepeek-1.0.jar
)
```

The default uses smtp.gmail.com on port 587 with STARTTLS. The site can run
without these settings. In that case the recovery form reports that email
delivery is unavailable. Tests use a local mail substitute.

## Reviews and analytics

Open a product comparison and scroll to Shopper reviews. Each active shopper can publish, update or remove one rating per model and variant. The summary covers active accounts. The panel displays up to 30 entries with your own first. Reviews do not confirm a purchase.

Open Admin → Analytics for the last 30 days or 12 months in India time. Successful searches increment daily totals per normalised term without an account identifier. Clearing personal history does not remove aggregate counts. Top queries and winning stores cover the period since this feature was installed. Each store tied at the lowest known total gets a count only when two or more distinct stores have comparable totals for the variant in the search batch. Active alerts count configured targets on accounts that are not suspended.

See DEPLOYMENT.md for Java and Docker hosting options.
