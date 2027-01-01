package io.github.miningcomms;

import io.github.miningcomms.core.Prices;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.zip.GZIPInputStream;

/** Keeps recent public Bazaar prices from Hypixel, and auction prices from SkyCofl. Nothing about the player is sent. */
final class Bazaar {
	private static final URI SOURCE = URI.create("https://api.hypixel.net/v2/skyblock/bazaar");
	/** Auction prices provided by SkyCofl, https://sky.coflnet.com. Asked one item at a time, and only for items the player found. */
	private static final String AUCTION = "https://sky.coflnet.com/api/item/price/";
	private static final List<String> RARITIES = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC");
	private static final long AUCTION_FRESH_MILLIS = 30 * 60_000;
	private static final long AUCTION_GAP_MILLIS = 2000;
	private static final long AUCTION_PAUSE_MILLIS = 5 * 60_000;
	private static final long FRESH_MILLIS = 5 * 60_000;
	private static final long RETRY_MILLIS = 60_000;

	private HttpClient http;
	private volatile Prices prices = new Prices(Map.of());
	private volatile long updatedAt;
	private volatile boolean failed;
	private volatile boolean loading;
	private long askedAt;
	/** Lowest price by id, or 0 for items nobody is selling. */
	private volatile Map<String, Double> auctions = Map.of();
	private final Map<String, Long> auctionAskedAt = new HashMap<>();
	private volatile boolean auctionsLoading;
	private volatile long auctionsNextAt;

	Prices prices() {
		return prices;
	}

	/** Call while prices are needed. Looks up at most one item every two seconds, each at most twice an hour. */
	void keepAuctionsFresh(boolean wanted) {
		if (!wanted) {
			if (!auctions.isEmpty()) setAuctions(Map.of());
			auctionAskedAt.clear();
			return;
		}
		long now = System.currentTimeMillis();
		if (auctionsLoading || now < auctionsNextAt) return;
		for (String id : prices.notOnBazaar()) {
			if (now - auctionAskedAt.getOrDefault(id, 0L) < AUCTION_FRESH_MILLIS) continue;
			auctionAskedAt.put(id, now);
			String path = auctionPath(id);
			if (path == null) continue;
			auctionsNextAt = now + AUCTION_GAP_MILLIS;
			auctionsLoading = true;
			get(URI.create(AUCTION + path)).thenAcceptAsync(response -> {
				// Too many requests, or trouble on their side: leave them alone for a while.
				if (response.statusCode() == 429 || response.statusCode() >= 500) auctionsNextAt = System.currentTimeMillis() + AUCTION_PAUSE_MILLIS;
				double lowest = parse(response, Prices::readLowest);
				Map<String, Double> updated = new HashMap<>(auctions);
				updated.put(id, lowest);
				setAuctions(updated);
			}).whenComplete((done, error) -> {
				if (error != null) MiningCommsClient.LOGGER.warn("Could not get the auction price of " + id, error);
				auctionsLoading = false;
			});
			return;
		}
	}

	/** @return where to ask about this item, or null if it is not one that can be auctioned */
	static String auctionPath(String id) {
		int split = id.indexOf(';');
		if (split > 0 && split == id.length() - 2) {
			int rarity = id.charAt(split + 1) - '0';
			String pet = id.substring(0, split);
			return pet.matches("[A-Z0-9_]+") && rarity >= 0 && rarity < RARITIES.size() ? "PET_" + pet + "/bin?Rarity=" + RARITIES.get(rarity) : null;
		}
		return id.matches("[A-Z0-9_]+") ? id + "/bin" : null;
	}

	private synchronized void setAuctions(Map<String, Double> lowest) {
		auctions = lowest;
		prices = prices.withAuctions(lowest);
	}

	private synchronized void setPrices(Prices fresh) {
		prices = fresh.withAuctions(auctions);
	}

	/** Call while prices are needed. Downloads in the background, and only when the last copy is old. */
	void keepFresh() {
		long now = System.currentTimeMillis();
		if (loading || now - askedAt < (failed || updatedAt == 0 ? RETRY_MILLIS : FRESH_MILLIS)) return;
		askedAt = now;
		loading = true;
		get(SOURCE).thenAcceptAsync(this::read).whenComplete((done, error) -> {
			failed = error != null;
			if (failed) MiningCommsClient.LOGGER.warn("Could not get Bazaar prices", error);
			loading = false;
		});
	}

	private CompletableFuture<HttpResponse<InputStream>> get(URI from) {
		if (http == null) http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
		HttpRequest request = HttpRequest.newBuilder(from).timeout(Duration.ofSeconds(30))
				.header("User-Agent", "mining-commission-tracker").header("Accept-Encoding", "gzip").build();
		return http.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
	}

	private void read(HttpResponse<InputStream> response) {
		Prices fresh = parse(response, Prices::read);
		if (fresh.isEmpty()) throw new IllegalStateException("There were no prices in the answer");
		setPrices(fresh);
		updatedAt = System.currentTimeMillis();
	}

	private interface Parser<T> {
		T read(Reader in) throws IOException;
	}

	private static <T> T parse(HttpResponse<InputStream> response, Parser<T> parser) {
		try (InputStream body = response.body()) {
			if (response.statusCode() != 200) throw new IOException(response.uri().getHost() + " answered " + response.statusCode());
			boolean zipped = response.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip");
			return parser.read(new InputStreamReader(zipped ? new GZIPInputStream(body) : body, StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	String status() {
		if (updatedAt == 0) return failed ? "Couldn't get prices, trying again soon" : "Getting Bazaar prices...";
		long minutes = (System.currentTimeMillis() - updatedAt) / 60_000;
		return "Bazaar prices, " + (minutes < 1 ? "just now" : minutes + " min ago");
	}
}
