---
name: tv-home-data
description: Where every piece of data on the Home Plus TV screen comes from (addons/home-info) and how to add or change a source — Netflix India Top 10, curated Prime Video/YouTube/Hollywood picks, Spotify playlists, top stories with pictures, headlines, stock prices and stock news, weather, prayer times, screensaver photos. Use when adding a row, a feed, a stock, a playlist or a title, or when data on the TV looks wrong or stale.
---

# Home Info data sources

Home Info (`addons/home-info`, package `com.gathin.homeinfo`) has the internet permission; Home Plus does not.
Home Info fetches, stores in SharedPreferences `info`, and serves everything through
`content://com.gathin.homeinfo/items` (rows of `kind`, `text`). Pictures are files served by the same provider:
`/poster/<name>.img` (picks) and `/story/<name>.img` (stories). Home Plus re-queries on `notifyChange`.

`Fetch.refreshIfStale()` runs on every query; each source has its own "last fetched" key and interval.

| Kind | Source | Interval | Code |
|---|---|---|---|
| `news` | Google News RSS (World, India, US, Tech, Geopolitics) | 30 min | `Fetch.fetchNews` |
| `story` | RSS **with images**: BBC World, NDTV, Times of India, NYT US, BBC Tech; 4 each | 30 min | `Stories` |
| `pick` | Netflix India Top 10 + curated lists + Spotify | 12 h | `Picks` |
| `stock` | Yahoo Finance chart API, `name|price|previous|currency` | 15 min | `Fetch.fetchStocks` |
| `stock_news` | Google News, India edition, last 3 days, one per stock | 1 h | `Fetch.fetchStockNews` |
| `weather` | ipwho.is town + Open-Meteo | 30 min | `Fetch.fetchWeather` |
| `prayer`, `adhan_next` | IACC monthly table (or api.aladhan.com) | daily | `Prayers` |

The place is chosen on the TV (`LocationActivity`, saved by `Place`), unless `prayer.source` in `local.properties` fixes it. Never hard-code a town.

**To force a refetch after changing a fetcher**, bump its key (`picks_at_v4` → `picks_at_v5`, `stock_news_at_v3`
→ `v4`, …). The app is release-signed, not debuggable: `run-as` and clearing its prefs are not available.

## Picks (`Picks.java`)

Row format: `platform|title|tag|link|posterFile`. Home Plus sorts them into rows: `netflix` → Netflix row,
`spotify` → Spotify row, tag starting `Hollywood` → Hollywood row, the rest → Indian series.

- **Netflix**: `https://www.netflix.com/tudum/top10/india/tv` and `/india` (films). Split the HTML on
  `"PulseTop10ItemEntity:top10-`; per entity take the India rank (`"countryId":"IN","rank":N`), the title
  (`parentShow` title if present), the show id (`"parentShow":{"__typename":"Show",…"Video:<id>"`) and `sdpArt`
  (390×219). Link `https://www.netflix.com/title/<id>`. 10 series + 10 films. If Netflix changes the page, the
  curated rows still work; fix the regexes against a fresh download.
- **Curated** (`CURATED`): `{platform, title, tag, search phrase, Wikipedia page}`. Posters from the Wikipedia REST
  summary thumbnail, falling back to the page-images API (some pages answer "Internal error" on the summary when
  rate limited). Prime Video links are searches; YouTube links are searches.
- **Spotify** (`SPOTIFY`): `{playlist id, fallback name, tag}`. Name and cover from
  `https://open.spotify.com/oembed?url=https://open.spotify.com/playlist/<id>` (no key). Link
  `spotify:playlist:<id>` (opens in `com.spotify.tv.android`). Check an id with oEmbed before adding it; several
  editorial ids return nothing.
- Keep each row long enough to drift: at least ~8 tiles wider than the 848 dp the row shows.

## Stories (`Stories.java`)

`FEEDS = {topic, source shown, RSS URL}`; the image is `media:thumbnail`, `media:content` or `enclosure`. BBC's
`/ace/standard/240/` becomes `/480/`. Google News is not usable here: it carries no images.

## Stocks and stock news

Switched off (`Fetch.MARKET = false`); the owner wants no market information on the TV, and the array below is
empty. `home-info/app/src/main/res/values/theme_settings.xml`, array `stocks`:
`Yahoo symbol|name shown|words a headline must contain`.

- Third field: comma-separated words; `-` means no headlines.
- Headlines skip quote pages (`share price`, `stock price`, `live nse`, `quote`, …) and must contain one of the
  words; bare tickers match unrelated news, so use the company name.
- Currency comes from Yahoo's `meta.currency`; Home shows ₹ for INR, $ for USD.

## Screensaver photos (`home-plus/app/src/main/assets/photos`)

- Wikimedia Commons **Featured pictures**, landscape (width ≥ 1.25 × height, ≥ 1600 px), licence CC0 / public
  domain / CC BY / CC BY-SA. Query the Commons API slowly (it answers 429 to bursts; wait 3 s+ and back off).
- Download the 1920 px thumbnail, recompress (`sips -s format jpeg -s formatOptions 50 -Z 1920`), drop panoramas.
- Every photo needs a line in `CREDITS.txt`: `file|place|author|licence|source page`. HomeDream shows place, author
  and licence while the photo is on screen — required by CC BY-SA.

## Privacy

Fetches carry no account and no personal data. Do not add sources that need the owner's credentials, and never
put the owner's name, address or Wi-Fi name in a URL.
