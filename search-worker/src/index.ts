/**
 * Search Worker
 * İnternette arama yapma ve web içeriği çekme.
 *
 * Bindings:
 *   AI      — Workers AI (Web Search API: env.AI.websearch())
 *   BROWSER — Browser Run (web scraping, screenshot, crawl)
 *
 * Web Search API sağlayıcıları: ceramic, exa, linkup
 */

interface Env {
  AI: Ai;
  BROWSER: BrowserWorker;
  EXA_API_KEY?: string;
  CERAMIC_API_KEY?: string;
  LINKUP_API_KEY?: string;
}

interface SearchResult {
  title: string;
  url: string;
  description: string;
}

type SearchProvider = "ceramic" | "exa" | "linkup";

interface SearchAttempt {
  provider: SearchProvider;
  status: "ok" | "empty" | "error";
  message?: string;
}

async function searchWithFallback(
  env: Env,
  query: string,
  limit: number,
  selectedProvider: SearchProvider,
  byokAlias?: string,
): Promise<{ results: SearchResult[]; provider: SearchProvider | null; attempts: SearchAttempt[] }> {
  const providers: SearchProvider[] = [
    selectedProvider,
    ...(["exa", "linkup", "ceramic"] as SearchProvider[]).filter((p) => p !== selectedProvider),
  ];
  const attempts: SearchAttempt[] = [];

  for (const provider of providers) {
    try {
      const params: Record<string, unknown> = {
        gatewayId: "default",
        query,
        provider,
        limit,
      };
      if (byokAlias) params.byokAlias = byokAlias;

      const response = await env.AI.websearch(
        params as Parameters<typeof env.AI.websearch>[0],
      );
      if (!response.ok) {
        attempts.push({ provider, status: "error", message: `HTTP ${response.status}` });
        continue;
      }

      const payload = await response.json() as { items?: SearchResult[]; results?: SearchResult[] };
      // Cloudflare Web Search API returns "items"; keep "results" for older compatible responses.
      const results = Array.isArray(payload.items)
        ? payload.items
        : Array.isArray(payload.results) ? payload.results : [];
      attempts.push({ provider, status: results.length ? "ok" : "empty" });
      if (results.length) return { results, provider, attempts };
    } catch (error) {
      attempts.push({
        provider,
        status: "error",
        message: error instanceof Error ? error.message : "Bilinmeyen sağlayıcı hatası",
      });
    }
  }

  return { results: [], provider: null, attempts };
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname;

    if (request.method === "OPTIONS") {
      return new Response(null, {
        headers: {
          "Access-Control-Allow-Origin": "*",
          "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
          "Access-Control-Allow-Headers": "Content-Type",
        },
      });
    }

    try {
      // --- Web Arama (Web Search API) ---
      if (path === "/search" && request.method === "POST") {
        const { query, provider, limit, byokAlias } = await request.json() as {
          query: string;
          provider?: "ceramic" | "exa" | "linkup";
          limit?: number;
          byokAlias?: string;
        };

        if (!query?.trim()) {
          return Response.json({ success: false, message: "Arama metni boş olamaz." }, { status: 400 });
        }
        const selectedProvider = provider ?? "exa";
        const outcome = await searchWithFallback(env, query.trim(), limit ?? 5, selectedProvider, byokAlias);
        const hadProviderResponse = outcome.attempts.some((a) => a.status === "ok" || a.status === "empty");

        if (!outcome.results.length && !hadProviderResponse) {
          return Response.json({
            success: false,
            message: "Arama sağlayıcılarına bağlanılamadı. " + outcome.attempts.map((a) => `${a.provider}: ${a.message ?? a.status}`).join(" | "),
            attempts: outcome.attempts,
          }, { status: 502 });
        }

        return Response.json({
          success: true,
          query: query.trim(),
          provider: outcome.provider,
          results: outcome.results,
          message: outcome.results.length ? undefined : "Bu sorgu için arama sonucu bulunamadı.",
          attempts: outcome.attempts,
        });
      }

      // --- Arama + AI Özetleme ---
      if (path === "/search-and-summarize" && request.method === "POST") {
        const { query, provider, limit, byokAlias } = await request.json() as {
          query: string;
          provider?: "ceramic" | "exa" | "linkup";
          limit?: number;
          byokAlias?: string;
        };

        if (!query?.trim()) {
          return Response.json({ success: false, message: "Arama metni boş olamaz." }, { status: 400 });
        }
        const selectedProvider = provider ?? "exa";
        const outcome = await searchWithFallback(env, query.trim(), limit ?? 6, selectedProvider, byokAlias);
        const results = outcome.results;
        const hadProviderResponse = outcome.attempts.some((a) => a.status === "ok" || a.status === "empty");

        if (!results.length && !hadProviderResponse) {
          return Response.json({
            success: false,
            message: "Arama sağlayıcılarına bağlanılamadı. Cloudflare AI Gateway sağlayıcı ayarlarını ve API anahtarlarını kontrol edin.",
            attempts: outcome.attempts,
          }, { status: 502 });
        }

        if (results.length === 0) {
          return Response.json({
            success: true,
            query: query.trim(),
            answer: "Arama sağlayıcılarına ulaşıldı ancak bu sorgu için sonuç bulunamadı. Daha kısa veya farklı kelimelerle tekrar deneyin.",
            sources: [],
            provider: null,
            attempts: outcome.attempts,
          });
        }

        const context = results
          .map((r, i) => `[${i + 1}] ${r.title}\nURL: ${r.url}\n${r.description}`)
          .join("\n\n");

        const aiResult = await env.AI.run("@cf/meta/llama-3.3-70b-instruct-fp8-fast", {
          messages: [
            {
              role: "system",
              content: "Sen bir araştırma asistanısın. Verilen web arama sonuçlarına dayanarak kullanıcının sorusunu cevapla. Cevabında kaynakları belirt.",
            },
            {
              role: "user",
              content: `Soru: ${query}\n\nWeb arama sonuçları:\n${context}`,
            },
          ],
        }) as { response?: string };

        return Response.json({
          success: true,
          query: query.trim(),
          provider: outcome.provider,
          answer: aiResult.response,
          sources: results.map((r) => ({ title: r.title, url: r.url })),
          attempts: outcome.attempts,
        });
      }

      // --- Web Sayfası İçeriğini Çek (Browser Run) ---
      if (path === "/scrape" && request.method === "POST") {
        const { targetUrl } = await request.json() as { targetUrl: string };

        const scrapeResult = await env.BROWSER.quickAction("scrape", {
          url: targetUrl,
          elements: [{ selector: "body" }],
        });

        return Response.json({
          success: true,
          url: targetUrl,
          content: scrapeResult,
        });
      }

      // --- Web Sayfasını Markdown'a Çevir (Browser Run) ---
      if (path === "/markdown" && request.method === "POST") {
        const { targetUrl } = await request.json() as { targetUrl: string };

        const markdownResult = await env.BROWSER.quickAction("markdown", {
          url: targetUrl,
        });

        return Response.json({
          success: true,
          url: targetUrl,
          markdown: markdownResult,
        });
      }

      // --- Ekran Görüntüsü Al (Browser Run) ---
      if (path === "/screenshot" && request.method === "POST") {
        const { targetUrl } = await request.json() as { targetUrl: string };

        const screenshotResult = await env.BROWSER.quickAction("screenshot", {
          url: targetUrl,
        });

        return new Response(screenshotResult, {
          headers: { "Content-Type": "image/png" },
        });
      }

      // --- Web Sitesini Tara (Crawl) ---
      if (path === "/crawl" && request.method === "POST") {
        const { targetUrl, limit } = await request.json() as {
          targetUrl: string;
          limit?: number;
        };

        const crawlResult = await env.BROWSER.quickAction("crawl", {
          url: targetUrl,
          limit: limit ?? 10,
        });

        return Response.json({
          success: true,
          url: targetUrl,
          result: crawlResult,
        });
      }

      // --- Sağlık ---
      if (path === "/health") {
        return Response.json({ status: "ok", worker: "search-worker" });
      }

      return Response.json({ error: "Geçersiz endpoint" }, { status: 404 });
    } catch (err) {
      return Response.json(
        { error: err instanceof Error ? err.message : "Bilinmeyen hata" },
        { status: 500 },
      );
    }
  },
};
