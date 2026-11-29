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

type SearchProvider = "duckduckgo";

interface SearchAttempt {
  provider: SearchProvider;
  status: "ok" | "empty" | "error";
  message?: string;
}

function decodeHtml(value: string): string {
  return value
    .replace(/&amp;/g, "&").replace(/&quot;/g, '"').replace(/&#39;|&apos;/g, "'")
    .replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&nbsp;/g, " ")
    .replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(Number(n)))
    .replace(/&#x([0-9a-f]+);/gi, (_, n) => String.fromCodePoint(parseInt(n, 16)));
}

function stripTags(value: string): string {
  return decodeHtml(value.replace(/<[^>]*>/g, " ").replace(/\s+/g, " ")).trim();
}


async function readSearchPage(result: SearchResult): Promise<string> {
  try {
    const response = await fetch(result.url, {
      headers: {
        "User-Agent": "Mozilla/5.0 (compatible; VTAI/1.0)",
        "Accept": "text/html,application/xhtml+xml,text/plain",
      },
    });
    if (!response.ok) return "";
    const type = response.headers.get("content-type") ?? "";
    if (!type.includes("text/html") && !type.includes("text/plain")) return "";
    const raw = await response.text();
    const cleaned = raw
      .replace(/<script[\\s\\S]*?<\\/script>/gi, " ")
      .replace(/<style[\\s\\S]*?<\\/style>/gi, " ")
      .replace(/<noscript[\\s\\S]*?<\\/noscript>/gi, " ")
      .replace(/<(nav|footer|header|svg|form)[^>]*>[\\s\\S]*?<\\/\\1>/gi, " ")
      .replace(/<[^>]+>/g, " ");
    return stripTags(cleaned).slice(0, 6500);
  } catch {
    return "";
  }
}

async function enrichSearchResults(results: SearchResult[]): Promise<SearchResult[]> {
  return Promise.all(results.slice(0, 4).map(async (result) => {
    const pageText = await readSearchPage(result);
    return pageText.length > 250 ? { ...result, description: pageText } : result;
  }));
}
\nasync function searchWithFallback(
  _env: Env,
  query: string,
  limit: number,
): Promise<{ results: SearchResult[]; provider: SearchProvider | null; attempts: SearchAttempt[] }> {
  const attempts: SearchAttempt[] = [];
  try {
    const body = new URLSearchParams({ q: query, kl: "tr-tr" });
    const response = await fetch("https://html.duckduckgo.com/html/", {
      method: "POST",
      headers: {
        "Content-Type": "application/x-www-form-urlencoded",
        "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36",
        "Accept": "text/html,application/xhtml+xml",
        "Referer": "https://html.duckduckgo.com/",
      },
      body: body.toString(),
    });
    if (!response.ok) {
      attempts.push({ provider: "duckduckgo", status: "error", message: `HTTP ${response.status}` });
      return { results: [], provider: null, attempts };
    }
    const html = await response.text();
    if (/anomaly-modal|bots use DuckDuckGo|select all squares/i.test(html)) {
      attempts.push({ provider: "duckduckgo", status: "error", message: "DuckDuckGo otomatik istekleri geçici olarak sınırladı." });
      return { results: [], provider: null, attempts };
    }

    const results: SearchResult[] = [];
    const blocks = html.match(/<div[^>]*class=["'][^"']*result[^"']*["'][\s\S]*?<\/div>\s*<\/div>/gi) ?? [];
    for (const block of blocks) {
      const linkMatch = block.match(/<a[^>]*class=["'][^"']*result__a[^"']*["'][^>]*href=["']([^"']+)["'][^>]*>([\s\S]*?)<\/a>/i);
      if (!linkMatch) continue;
      let resultUrl = decodeHtml(linkMatch[1]);
      try {
        const parsed = new URL(resultUrl, "https://duckduckgo.com");
        const target = parsed.searchParams.get("uddg");
        if (target) resultUrl = target;
      } catch {}
      if (!/^https?:\/\//i.test(resultUrl)) continue;
      const snippetMatch = block.match(/class=["'][^"']*result__snippet[^"']*["'][^>]*>([\s\S]*?)<\/[^>]+>/i);
      results.push({
        title: stripTags(linkMatch[2]),
        url: resultUrl,
        description: snippetMatch ? stripTags(snippetMatch[1]) : "",
      });
      if (results.length >= Math.min(Math.max(limit, 1), 10)) break;
    }
    attempts.push({ provider: "duckduckgo", status: results.length ? "ok" : "empty" });
    return { results, provider: results.length ? "duckduckgo" : null, attempts };
  } catch (error) {
    attempts.push({
      provider: "duckduckgo",
      status: "error",
      message: error instanceof Error ? error.message : "Bilinmeyen arama hatası",
    });
    return { results: [], provider: null, attempts };
  }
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
        const { query, limit } = await request.json() as { query: string; limit?: number };
        if (!query?.trim()) {
          return Response.json({ success: false, message: "Arama metni boş olamaz." }, { status: 400 });
        }
        const outcome = await searchWithFallback(env, query.trim(), limit ?? 5);
        if (!outcome.results.length && outcome.attempts[0]?.status === "error") {
          return Response.json({
            success: false,
            message: "Ücretsiz DuckDuckGo aramasına ulaşılamadı. " + (outcome.attempts[0].message ?? "Biraz sonra tekrar deneyin."),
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
        const { query, limit } = await request.json() as { query: string; limit?: number };
        if (!query?.trim()) {
          return Response.json({ success: false, message: "Arama metni boş olamaz." }, { status: 400 });
        }
        const outcome = await searchWithFallback(env, query.trim(), limit ?? 6);
        const results = outcome.results;
        if (!results.length && outcome.attempts[0]?.status === "error") {
          return Response.json({
            success: false,
            message: "Ücretsiz DuckDuckGo aramasına ulaşılamadı. " + (outcome.attempts[0].message ?? "Biraz sonra tekrar deneyin."),
            attempts: outcome.attempts,
          }, { status: 502 });
        }
        if (results.length === 0) {
          return Response.json({
            success: true,
            query: query.trim(),
            answer: "DuckDuckGo araması tamamlandı ancak bu sorgu için sonuç bulunamadı. Daha kısa veya farklı kelimelerle tekrar deneyin.",
            sources: [],
            provider: null,
            attempts: outcome.attempts,
          });
        }
        const enrichedResults = await enrichSearchResults(results);
        const context = enrichedResults
          .map((r, i) => `[${i + 1}] ${r.title}\\nURL: ${r.url}\\nSayfa içeriği / arama özeti:\\n${r.description}`)
          .join("\\n\\n");
        const aiResult = await env.AI.run("@cf/meta/llama-3.3-70b-instruct-fp8-fast", {
          messages: [
            {
              role: "system",
              content: "Sen VT AI adlı Türkçe bir araştırma asistanısın. HER ZAMAN yalnızca düzgün ve doğal Türkçe yaz. Başka dillerden kelime kullanma. Yalnızca verilen arama sonuçları ve sayfa içeriklerinde açıkça bulunan bilgilere dayan. Güncel duyurularda ilçe, mahalle, başlangıç saati, tahmini bitiş saati ve durum bilgilerini kaynakta yazdığı şekilde aktar. Kaynaklar çelişirse çelişkiyi açıkça belirt; tarih/saat bilgisi daha yeni olan kaynağı önceliklendir, ancak resmi kurum kaynağı varsa onu esas al. Tarih veya güncellik bilgisi yoksa güncelmiş gibi sunma. Bulunmayan saat, mahalle veya sayı üretme. Kesinti kayıtlarını aktif ve süresi dolmuş olarak ayır; tahmini bitiş saatinin garanti olmadığını belirt. Bilgi yoksa açıkça bulunamadığını söyle. Yanıtı kısa başlıklar ve maddelerle düzenle. Kaynakları [1], [2] biçiminde belirt."
            },
            { role: "user", content: `Soru: ${query}\\n\\nAşağıdaki web sayfalarının içeriği ve arama sonuçları:\\n${context}` },
          ],
        }) as { response?: string };
        return Response.json({
          success: true,
          query: query.trim(),
          provider: outcome.provider,
          answer: aiResult.response,
          sources: enrichedResults.map((r) => ({ title: r.title, url: r.url })),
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
