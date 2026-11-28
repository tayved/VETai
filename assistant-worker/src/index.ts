interface Env {
  GEMINI_API_KEY?: string;
  OPENAI_API_KEY?: string;
  OPENROUTER_API_KEY?: string;
  DEEPSEEK_API_KEY?: string;
  MISTRAL_API_KEY?: string;
  XAI_API_KEY?: string;
}

type Provider = "gemini" | "openai" | "claude" | "deepseek" | "mistral" | "grok";
type Route = { provider: Provider; reason: string };

const MODELS: Record<Provider, string> = {
  gemini: "gemini-3.5-flash-lite",
  openai: "gpt-5.5",
  claude: "anthropic/claude-sonnet-4.5",
  deepseek: "deepseek-flash",
  mistral: "mistral-large-latest",
  grok: "grok-4",
};

const KEY_NAMES: Record<Provider, keyof Env> = {
  gemini: "GEMINI_API_KEY",
  openai: "OPENAI_API_KEY",
  claude: "OPENROUTER_API_KEY",
  deepseek: "DEEPSEEK_API_KEY",
  mistral: "MISTRAL_API_KEY",
  grok: "XAI_API_KEY",
};

function chooseRoute(message: string): Route {
  const m = message.toLocaleLowerCase("tr-TR");
  if (/\b(güncel|bugün|şu anda|son dakika|haber|2026|bu hafta|şimdi|current|latest|news)\b/.test(m))
    return { provider: "grok", reason: "Güncel bilgi veya zaman duyarlı soru" };
  if (/\b(kod|kodlama|programla|programlama|python|javascript|kotlin|java|sql|html|css|debug|hata ayıkla|algoritma|api)\b/.test(m))
    return { provider: "deepseek", reason: "Kodlama ve teknik problem çözme" };
  if (/\b(uzun belge|rapor|resmî yazı|resmi yazı|dilekçe|makale|metni düzenle|metni yeniden yaz|özetle|özet|belge analizi|sözleşme)\b/.test(m))
    return { provider: "claude", reason: "Uzun metin, belge ve yazım çalışması" };
  if (/\b(matematik|denklem|mantık|ispat|hesapla|problem çöz|akıl yürüt|adım adım çöz)\b/.test(m))
    return { provider: "openai", reason: "Matematik ve mantıksal akıl yürütme" };
  if (/\b(çevir|tercüme|türkçe|ingilizce|dil bilgisi|imla|yazım kuralı)\b/.test(m))
    return { provider: "mistral", reason: "Çeviri ve çok dilli metin" };
  return { provider: "gemini", reason: "Genel amaçlı soru ve Türkçe sohbet" };
}

function available(env: Env, p: Provider): boolean {
  return Boolean(env[KEY_NAMES[p]]);
}

function fallbackOrder(preferred: Provider): Provider[] {
  const all: Provider[] = ["gemini", "openai", "claude", "deepseek", "mistral", "grok"];
  return [preferred, ...all.filter((p) => p !== preferred)];
}

async function readJson(response: Response): Promise<any> {
  const raw = await response.text();
  try { return JSON.parse(raw); } catch { throw new Error(`Servis geçerli JSON döndürmedi (HTTP ${response.status}). ${raw.slice(0, 180)}`); }
}

async function callProvider(env: Env, provider: Provider, message: string): Promise<string> {
  const key = env[KEY_NAMES[provider]];
  if (!key) throw new Error(`${provider} API anahtarı tanımlı değil.`);
  const model = MODELS[provider];
  const system = "Sen VT AI adlı Türkçe kişisel asistansın. Kullanıcı başka dil istemedikçe açık, doğru ve doğal Türkçe cevap ver. Emin olmadığın bilgiyi uydurma.";

  if (provider === "gemini") {
    const res = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "x-goog-api-key": key },
      body: JSON.stringify({ systemInstruction: { parts: [{ text: system }] }, contents: [{ role: "user", parts: [{ text: message }] }], generationConfig: { temperature: 0.7, maxOutputTokens: 2048 } }),
      signal: AbortSignal.timeout(25000),
    });
    const data = await readJson(res);
    if (!res.ok) throw new Error(data.error?.message || `Gemini HTTP ${res.status}`);
    const answer = data.candidates?.[0]?.content?.parts?.map((p: any) => p.text || "").join("").trim();
    if (!answer) throw new Error("Gemini boş yanıt döndürdü.");
    return answer;
  }

  const endpoints: Record<Exclude<Provider, "gemini">, string> = {
    claude: "https://openrouter.ai/api/v1/chat/completions",
    openai: "https://api.openai.com/v1/chat/completions",
    deepseek: "https://api.deepseek.com/chat/completions",
    mistral: "https://api.mistral.ai/v1/chat/completions",
    grok: "https://api.x.ai/v1/chat/completions",
  };
  const res = await fetch(endpoints[provider], {
    method: "POST",
    headers: { "Content-Type": "application/json", "Authorization": `Bearer ${key}` },
    body: JSON.stringify({ model, messages: [{ role: "system", content: system }, { role: "user", content: message }], temperature: 0.7, max_tokens: 2048 }),
    signal: AbortSignal.timeout(25000),
  });
  const data = await readJson(res);
  if (!res.ok) throw new Error(data.error?.message || `${provider} HTTP ${res.status}`);
  const answer = data.choices?.[0]?.message?.content;
  if (typeof answer !== "string" || !answer.trim()) throw new Error(`${provider} boş yanıt döndürdü.`);
  return answer.trim();
}


type ManagedProfile = { id?: string; name?: string; endpoint?: string; model?: string; apiKey?: string };

async function callManaged(profile: ManagedProfile, message: string): Promise<string> {
  const endpoint = (profile.endpoint || "").trim();
  const model = (profile.model || "").trim();
  const key = (profile.apiKey || "").trim();
  if (!endpoint.startsWith("https://") || !endpoint.includes("/chat/completions") || !model || !key)
    throw new Error("API profili eksik veya geçersiz.");
  const parsed = new URL(endpoint);
  if (parsed.username || parsed.password || ["localhost", "127.0.0.1", "::1"].includes(parsed.hostname) ||
      /^(10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)/.test(parsed.hostname))
    throw new Error("Güvenlik nedeniyle bu API adresine izin verilmiyor.");
  const res = await fetch(endpoint, {
    method: "POST",
    headers: { "Content-Type": "application/json", "Authorization": `Bearer ${key}` },
    body: JSON.stringify({ model, messages: [
      { role: "system", content: "Sen VT AI adlı Türkçe kişisel asistansın. Kullanıcı başka dil istemedikçe açık, doğru ve doğal Türkçe cevap ver. Emin olmadığın bilgiyi uydurma." },
      { role: "user", content: message }
    ], temperature: 0.7, max_tokens: 2048 }),
    signal: AbortSignal.timeout(25000),
  });
  const data = await readJson(res);
  if (!res.ok) throw new Error(data.error?.message || `Özel API HTTP ${res.status}`);
  const answer = data.choices?.[0]?.message?.content;
  if (typeof answer !== "string" || !answer.trim()) throw new Error("Özel API boş yanıt döndürdü.");
  return answer.trim();
}

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type",
};

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { headers: cors });
    if (url.pathname === "/health" && request.method === "GET") {
      const configured = (Object.keys(KEY_NAMES) as Provider[]).filter((p) => available(env, p));
      return Response.json({ success: true, service: "vt-ai-assistant-api", configuredProviders: configured }, { headers: cors });
    }
    if (url.pathname === "/" && request.method === "GET") {
      return Response.json({ success: true, name: "VT AI Multi-Provider API", endpoint: "POST /chat", routing: "automatic" }, { headers: cors });
    }
    if (url.pathname !== "/chat" || request.method !== "POST")
      return Response.json({ success: false, error: "Endpoint bulunamadı." }, { status: 404, headers: cors });

    try {
      const body = await request.json() as { message?: string; provider?: string; apiProfiles?: ManagedProfile[]; attachments?: { name?: string; mimeType?: string; size?: number; data?: string }[] };
      let message = (body.message || "").trim();
      const attachments = Array.isArray(body.attachments) ? body.attachments.slice(0, 10) : [];
      let totalBytes = 0;
      const attachmentNotes: string[] = [];
      for (const file of attachments) {
        const name = String(file.name || "dosya").slice(0, 180);
        const mime = String(file.mimeType || "application/octet-stream").toLowerCase();
        const encoded = String(file.data || "");
        if (!encoded || encoded.length > 6 * 1024 * 1024) throw new Error("Dosya verisi eksik veya dosya boyutu sınırı aşıldı.");
        const bytes = Uint8Array.from(atob(encoded), c => c.charCodeAt(0));
        totalBytes += bytes.byteLength;
        if (bytes.byteLength > 4 * 1024 * 1024 || totalBytes > 10 * 1024 * 1024) throw new Error("Dosya sınırı aşıldı (dosya başına 4 MB, toplam 10 MB).");
        if (/^(text\/|application\/(json|xml))/.test(mime) || /\.(txt|csv|json|xml|md|log|html?)$/i.test(name)) {
          const text = new TextDecoder().decode(bytes).slice(0, 30000);
          attachmentNotes.push("\n\n[Dosya: " + name + "]\n" + text);
        } else {
          attachmentNotes.push("\n[Ek dosya: " + name + ", tür: " + mime + ". Bu dosya alındı ancak bu sürümde içeriği metne dönüştürülmedi.]");
        }
      }
      if (attachmentNotes.length) message += "\n\nEkli dosyalar:" + attachmentNotes.join("");
      if (!message.trim()) return Response.json({ success: false, error: "Mesaj veya dosya ekleyin." }, { status: 400, headers: cors });

      const managed = Array.isArray(body.apiProfiles) ? body.apiProfiles.slice(0, 10).find((p) => p && p.apiKey && p.endpoint && p.model) : undefined;
      if (managed) {
        try {
          const answer = await callManaged(managed, message);
          return Response.json({ success: true, provider: managed.name || "Özel API", model: managed.model, answer, routing: "managed" }, { headers: { "Content-Type": "application/json; charset=utf-8", ...cors } });
        } catch (e) {
          return Response.json({ success: false, error: "Uygulamada seçilen API yanıt veremedi.", details: e instanceof Error ? e.message : "Bilinmeyen hata" }, { status: 502, headers: cors });
        }
      }

      const route = chooseRoute(message);
      const requested = body.provider && body.provider !== "auto" && body.provider in KEY_NAMES
        ? body.provider as Provider : route.provider;
      const configured = fallbackOrder(requested).filter((p) => available(env, p));
      if (!configured.length) {
        return Response.json({ success: false, error: "Hiçbir yapay zekâ API anahtarı yapılandırılmamış.", requiredSecrets: Object.values(KEY_NAMES) }, { status: 503, headers: cors });
      }

      const errors: string[] = [];
      for (const provider of configured) {
        try {
          const answer = await callProvider(env, provider, message);
          return Response.json({
            success: true, provider, model: MODELS[provider], answer,
            routing: body.provider === "auto" || !body.provider ? "automatic" : "requested",
            routingReason: route.reason,
            fallbackUsed: provider !== requested,
          }, { headers: { "Content-Type": "application/json; charset=utf-8", ...cors } });
        } catch (e) {
          errors.push(`${provider}: ${e instanceof Error ? e.message : "bilinmeyen hata"}`);
        }
      }
      return Response.json({ success: false, error: "Yapılandırılmış yapay zekâ servislerinin hiçbiri yanıt veremedi.", details: errors }, { status: 502, headers: cors });
    } catch (e) {
      return Response.json({ success: false, error: e instanceof Error ? e.message : "Bilinmeyen hata" }, { status: 500, headers: cors });
    }
  },
};
