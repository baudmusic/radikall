/**
 * 转写和翻译的请求（spec 第 2 节）。默认硅基流动国内站：转写 Qwen/Qwen3-ASR-1.7B、翻译 deepseek-ai/DeepSeek-V4.1-Flash；
 * 设置页「高级：自定义」填了别家就按 OpenAI 兼容接口发（见 ../providers.ts）。
 * 浏览器直连（硅基流动、Groq、DeepSeek 都放行跨域），key 只在本机，不经过 Radikall 的 Worker。
 */
import { keyShape, normalizeKey } from "../keyFormat";
import { SF_BASE, SF_INTL_BASE, type Provider } from "../providers";

export { ASR_MODEL, MT_MODEL, SF_BASE, SF_INTL_BASE } from "../providers";

/** 带中文的 key 放不进请求头，fetch 会直接抛错，被当成断网一直重试：在这里说清楚是 key 的问题。 */
function authHeaders(provider: Provider): Record<string, string> {
  if (keyShape(provider.apiKey).nonAscii) throw new ApiError(401, "key 里混进了中文或其他字符");
  return provider.apiKey ? { Authorization: `Bearer ${provider.apiKey}` } : {};
}

/** 硅基流动的接口（默认组合，或者自定义里填的也是硅基流动）：可以带它专有的 enable_thinking 等参数。 */
const siliconFlowLike = (provider: Provider) => !provider.custom || /^https:\/\/api\.siliconflow\.(cn|com)\//.test(`${provider.baseUrl}/`);

const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

export class ApiError extends Error {
  constructor(readonly status: number, message: string, readonly kind: "http" | "network" = "http") {
    super(message);
  }
}

/**
 * fetch 本身抛错（不是 HTTP 错误码）多半是跨域被挡或断网：Safari 报「Load failed」，Chrome 报「Failed to fetch」。
 * 包成 ApiError(kind = network)，诊断里能分出来。
 *
 * 一律不走 HTTP 缓存：硅基流动的响应不带 Cache-Control，浏览器会启发式缓存，而缓存不区分 Authorization——
 * 实测换成一把无效 key 再请求国际站 /v1/models，拿到的是上一把 key 缓存下来的 200，key 校验就错了。
 */
async function request(url: string, init: RequestInit): Promise<Response> {
  try {
    return await fetch(url, { ...init, cache: "no-store" });
  } catch (error) {
    if ((error as { name?: string }).name === "AbortError") throw error;
    throw new ApiError(0, `网络或跨域错误：${(error as Error).message}`, "network");
  }
}

/** 限流让等的时间超过这么久就不在这里干等，把 429 交给调用方（界面上能提示，过一会再试）。 */
const MAX_RETRY_AFTER_S = 20;

/** 连不上（断网、切到后台被系统掐断）、429、5xx 都重试，按 retry-after 等，最多 tries 次。 */
async function withRetry(url: string, init: () => RequestInit, tries = 3): Promise<Response> {
  for (let attempt = 1; ; attempt++) {
    let response: Response;
    try {
      response = await request(url, init());
    } catch (error) {
      if (!(error instanceof ApiError) || attempt >= tries) throw error;
      await sleep(1000 * attempt);
      continue;
    }
    if (response.ok || attempt >= tries || !(response.status === 429 || response.status >= 500)) {
      return response;
    }
    const retryAfter = Number(response.headers.get("retry-after"));
    if (retryAfter > MAX_RETRY_AFTER_S) return response;
    await response.arrayBuffer().catch(() => undefined);
    await sleep(Number.isFinite(retryAfter) && retryAfter > 0 ? retryAfter * 1000 + 250 : 1000 * attempt);
  }
}

async function errorText(response: Response): Promise<string> {
  const text = await response.text().catch(() => "");
  try {
    const body = JSON.parse(text) as { message?: string; error?: { message?: string } };
    return body.message ?? body.error?.message ?? text.slice(0, 200);
  } catch {
    return text.slice(0, 200);
  }
}

export interface AsrResult {
  text: string;
  ms: number;
}

export async function transcribe(provider: Provider, m4a: Uint8Array, signal?: AbortSignal): Promise<AsrResult> {
  const t0 = performance.now();
  const response = await withRetry(`${provider.baseUrl}/audio/transcriptions`, () => {
    const form = new FormData();
    form.append("file", new Blob([m4a as unknown as BlobPart], { type: "audio/mp4" }), "chunk.m4a");
    form.append("model", provider.model);
    form.append("language", "ja");
    return { method: "POST", headers: authHeaders(provider), body: form, signal };
  });
  if (!response.ok) {
    throw new ApiError(response.status, `转写 HTTP ${response.status}：${await errorText(response)}`);
  }
  const body = (await response.json()) as { text?: string };
  return { text: (body.text ?? "").trim(), ms: performance.now() - t0 };
}

export interface ChatResult {
  content: string;
  ttftMs: number | null;
  totalMs: number;
  usage: { prompt_tokens?: number; completion_tokens?: number; prompt_cache_hit_tokens?: number } | null;
}

/** 流式 chat。onText 每收到一段就回调一次（参数是到目前为止的全部输出）。 */
export async function streamChat(
  provider: Provider,
  prompt: string,
  maxTokens: number,
  onText: (content: string) => void,
  signal?: AbortSignal,
  tries = 3,
  temperature = 0.3,
): Promise<ChatResult> {
  const t0 = performance.now();
  // 别家的接口只发 OpenAI 的标准参数：enable_thinking 是硅基流动的，有的服务见到不认识的参数会回 400。
  // 硅基流动上不带它，DeepSeek 默认先思考，首字从 0.3 s 变成 3 s（12-20 实测）。
  const body = JSON.stringify({
    model: provider.model,
    messages: [{ role: "user", content: prompt }],
    temperature,
    max_tokens: maxTokens,
    stream: true,
    ...(siliconFlowLike(provider) ? { stream_options: { include_usage: true }, enable_thinking: false } : {}),
  });
  const response = await withRetry(`${provider.baseUrl}/chat/completions`, () => ({
    method: "POST",
    headers: { ...authHeaders(provider), "Content-Type": "application/json" },
    body,
    signal,
  }), tries);
  if (!response.ok || response.body == null) {
    throw new ApiError(response.status, `翻译 HTTP ${response.status}：${await errorText(response)}`);
  }
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  let content = "";
  let ttftMs: number | null = null;
  let usage: ChatResult["usage"] = null;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    let newline: number;
    while ((newline = buffer.indexOf("\n")) >= 0) {
      const line = buffer.slice(0, newline).trim();
      buffer = buffer.slice(newline + 1);
      if (!line.startsWith("data:")) continue;
      const data = line.slice(5).trim();
      if (data === "[DONE]") continue;
      let json: { choices?: { delta?: { content?: string } }[]; usage?: ChatResult["usage"] };
      try {
        json = JSON.parse(data);
      } catch {
        continue;
      }
      const delta = json.choices?.[0]?.delta?.content;
      if (delta) {
        ttftMs ??= performance.now() - t0;
        content += delta;
        onText(content);
      }
      if (json.usage != null) usage = json.usage;
    }
  }
  return { content, ttftMs, totalMs: performance.now() - t0, usage };
}

export type KeyCheck =
  | { ok: true; ms: number }
  | {
      ok: false;
      reason: "empty" | "masked" | "chars" | "international" | "invalid" | "network" | "http";
      /** 服务器的 HTTP 状态码和原话（invalid / http 时有）。 */
      status?: number;
      detail?: string;
    };

/**
 * 校验 key（spec 第 8 节）：先请求国内站 /v1/models；401 / 403 时再用同一把 key 请求一次国际站，只用来判断、不切换。
 * 先在本地挡掉打码的 key 和带中文的 key；服务器拒绝时把状态码和原话带回去，设置页原样显示。
 */
export async function checkKey(raw: string): Promise<KeyCheck> {
  const key = normalizeKey(raw);
  if (key === "") return { ok: false, reason: "empty" };
  const shape = keyShape(key);
  if (shape.masked) return { ok: false, reason: "masked" };
  if (shape.nonAscii) return { ok: false, reason: "chars" };
  const t0 = performance.now();
  let response: Response;
  try {
    response = await request(`${SF_BASE}/models?type=text`, { headers: { Authorization: `Bearer ${key}` } });
  } catch (error) {
    return { ok: false, reason: "network", detail: (error as Error).message };
  }
  if (response.ok) {
    await response.arrayBuffer().catch(() => undefined);
    return { ok: true, ms: performance.now() - t0 };
  }
  const detail = await errorText(response);
  if (response.status === 401 || response.status === 403) {
    try {
      const intl = await request(`${SF_INTL_BASE}/models?type=text`, { headers: { Authorization: `Bearer ${key}` } });
      if (intl.ok) return { ok: false, reason: "international" };
    } catch {
      // 国际站连不上（国内网络常见）就只按国内站的结果算。
    }
    return { ok: false, reason: "invalid", status: response.status, detail };
  }
  return { ok: false, reason: "http", status: response.status, detail };
}

export type EndpointCheck = { ok: true; ms: number } | { ok: false; reason: "network" | "http"; status?: number; detail?: string };

/** 「高级：自定义」的验证：请求那一家的 /models（OpenAI 兼容接口都有），只看能不能连上、key 认不认。 */
export async function checkEndpoint(provider: Provider): Promise<EndpointCheck> {
  const t0 = performance.now();
  let response: Response;
  try {
    response = await request(`${provider.baseUrl}/models`, { headers: authHeaders(provider) });
  } catch (error) {
    if (error instanceof ApiError && error.kind === "http") return { ok: false, reason: "http", status: error.status, detail: error.message };
    return { ok: false, reason: "network", detail: (error as Error).message };
  }
  if (response.ok) {
    await response.arrayBuffer().catch(() => undefined);
    return { ok: true, ms: performance.now() - t0 };
  }
  return { ok: false, reason: "http", status: response.status, detail: await errorText(response) };
}
