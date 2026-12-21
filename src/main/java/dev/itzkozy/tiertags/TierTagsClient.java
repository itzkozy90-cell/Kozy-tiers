package dev.itzkozy.tiertags;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * TierTags: shows "HT1 | Name" above players. The tiers live in a tiers.json file that only the
 * owner can edit (it sits in the owner's GitHub repo). Players can't change it from the game.
 */
public class TierTagsClient implements ClientModInitializer {
	public static final String MOD_ID = "tiertags";
	private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	/** How often the file is downloaded again. */
	private static final int REFRESH_SECONDS = 120;

	/** lower-case player name -> tier text such as "HT1". Replaced as a whole on every refresh. */
	private static volatile Map<String, String> tiers = Map.of();

	private static final HttpClient HTTP = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(10))
		.followRedirects(HttpClient.Redirect.NORMAL)
		.build();

	@Override
	public void onInitializeClient() {
		String url = readUrl();
		if (url == null || url.isBlank() || url.contains("YOUR_GITHUB_NAME")) {
			LOGGER.warn("TierTags has no tiers URL set, so no tiers will be shown. See HOW-TO-BUILD.txt.");
			return;
		}

		ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
			Thread thread = new Thread(runnable, "TierTags-refresh");
			thread.setDaemon(true);
			return thread;
		});
		executor.scheduleWithFixedDelay(() -> refresh(url), 0, REFRESH_SECONDS, TimeUnit.SECONDS);
		LOGGER.info("TierTags loaded, reading tiers from {}", url);
	}

	private static String readUrl() {
		try (InputStream in = TierTagsClient.class.getResourceAsStream("/tiertags.properties")) {
			if (in == null) {
				return null;
			}
			Properties props = new Properties();
			props.load(in);
			String url = props.getProperty("tiers_url");
			return url == null ? null : url.trim();
		} catch (Exception e) {
			LOGGER.warn("TierTags could not read its settings", e);
			return null;
		}
	}

	private static void refresh(String url) {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(url))
				.timeout(Duration.ofSeconds(10))
				.header("User-Agent", "TierTags")
				.GET()
				.build();
			HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) {
				LOGGER.warn("TierTags got HTTP {} from the tiers file, keeping the old tiers", response.statusCode());
				return;
			}
			tiers = parse(response.body());
		} catch (Exception e) {
			// Keep whatever we had, a short network problem should not remove everyone's tier.
			LOGGER.warn("TierTags could not refresh tiers: {}", e.toString());
		}
	}

	/** Reads {"PlayerName": "HT1", ...}. Keys that start with "_" are comments and are skipped. */
	static Map<String, String> parse(String json) {
		Map<String, String> result = new HashMap<>();
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
			String name = entry.getKey().trim();
			JsonElement value = entry.getValue();
			if (name.isEmpty() || name.startsWith("_") || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
				continue;
			}
			String tier = value.getAsString().trim().toUpperCase(Locale.ROOT);
			if (tier.isEmpty() || tier.length() > 12) {
				continue;
			}
			result.put(name.toLowerCase(Locale.ROOT), tier);
		}
		return result;
	}

	/** Called from PlayerMixin. Returns the name with the tier in front, or null if the player has no tier. */
	public static Component decorate(String playerName, Component original) {
		if (playerName == null || original == null) {
			return null;
		}
		String tier = tiers.get(playerName.toLowerCase(Locale.ROOT));
		if (tier == null) {
			return null;
		}
		MutableComponent tag = Component.literal(tier)
			.setStyle(Style.EMPTY.withColor(colorFor(tier)).withBold(true));
		MutableComponent separator = Component.literal(" | ")
			.setStyle(Style.EMPTY.withColor(0x7F8C99));
		return Component.empty().append(tag).append(separator).append(original);
	}

	/** Tier 1 is gold, then orange, red, purple, blue-grey. LT is a little darker than HT. */
	private static int colorFor(String tier) {
		if (tier.length() == 3 && (tier.startsWith("HT") || tier.startsWith("LT"))) {
			char digit = tier.charAt(2);
			if (digit >= '1' && digit <= '5') {
				int[] palette = {0xFFC83D, 0xFF8A3D, 0xFF5555, 0xB07CFF, 0x8FA7B8};
				int color = palette[digit - '1'];
				return tier.startsWith("LT") ? darker(color) : color;
			}
		}
		return 0xCCCCCC;
	}

	private static int darker(int color) {
		int r = (int) (((color >> 16) & 0xFF) * 0.8f);
		int g = (int) (((color >> 8) & 0xFF) * 0.8f);
		int b = (int) ((color & 0xFF) * 0.8f);
		return (r << 16) | (g << 8) | b;
	}
}
