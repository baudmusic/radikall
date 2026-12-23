/**
 * 设置页「字幕与翻译（Beta）」：自动翻译的勾选、key、「更多」（测试、花费、模型、自定义服务）。
 * key 输入框和验证（spec 第 8 节）：没有预设下拉，只有一个国内站 key；
 * 验证时先请求国内站，401 再用同一把 key 问一次国际站，只用来判断是不是填错了站，不切换。
 * 验证代码在字幕引擎的 chunk 里，点「验证」时才下载。
 */
import { useEffect, useRef, useState } from "react";
import type { LanguageCode } from "../types";
import { ChevronIcon } from "../nowPlaying/icons";
import { subtitleCopy } from "./copy";
import { keyShape, normalizeKey } from "./keyFormat";
import { ASR_MODEL, customReady, MT_MODEL, normalizeBaseUrl, resolveProviders } from "./providers";
import { resetUsage, useUsage } from "./usage";
import { pickYamnetVariant, YAMNET_BUILDS, YAMNET_CACHE, YAMNET_DOWNLOAD_BYTES, YAMNET_MODEL } from "./yamnetAssets";
import { SettingsRow } from "../sections/SettingsRow";
import { haptic } from "../touchMotion";
import { translateCopy } from "../translate/copy";
import { translationTarget } from "../translate/prompts";
import { autoTranslate, setAutoTranslate, TRANSLATE_KINDS, type CustomEndpoint, updateSubtitleSettings, useSubtitleSettings } from "./settings";

const KEY_URL = "https://cloud.siliconflow.cn/account/ak";

/** 自动翻译哪几类：一行勾选，和页面上的「译」是同一个开关。界面是日文时没有这一行。 */
export function AutoTranslateRow({ language }: { language: LanguageCode }) {
  const settings = useSubtitleSettings();
  const copy = translateCopy(language);
  if (translationTarget(language) == null) return null;
  const ready = resolveProviders(settings).mt != null;
  return (
    <SettingsRow title={copy.autoTitle} subtitle={ready ? copy.autoHint : `${copy.autoHint}。${copy.needKey}`.replace(/。(?=[A-Z])/u, ". ")} stack>
      <div className="setting-picks">
        {TRANSLATE_KINDS.map((kind) => {
          const on = autoTranslate(settings, kind);
          return (
            <button
              key={kind}
              type="button"
              className={`pill pick ${on ? "on" : ""}`}
              data-press="pill"
              aria-pressed={on}
              onClick={() => {
                haptic();
                setAutoTranslate(kind, !on);
              }}
            >
              {on ? <TickIcon /> : null}
              {copy.kinds[kind]}
            </button>
          );
        })}
      </div>
    </SettingsRow>
  );
}

function TickIcon() {
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M5 12.5l4.5 4.5L19 7.5" />
    </svg>
  );
}

/** 1 元以下多留一位：一次测试约 ¥0.003，一小时约 ¥1。 */
const formatYuan = (value: number): string => (value <= 0 ? "0" : value < 0.001 ? "<0.001" : value < 1 ? value.toFixed(3) : value.toFixed(2));

/** key 填好以后只占一行，写这个月花了多少；要换再展开。 */
export function SubtitleKeyRow({ language }: { language: LanguageCode }) {
  const copy = subtitleCopy(language);
  const settings = useSubtitleSettings();
  const usage = useUsage();
  const [editing, setEditing] = useState(() => normalizeKey(settings.apiKey) === "");
  if (!editing) {
    return (
      <SettingsRow title={copy.keyTitle} subtitle={`${copy.keySaved} · ${copy.spendMonth(formatYuan(usage.thisMonth.yuan))}`}>
        <button type="button" className="settings-button" onClick={() => setEditing(true)}>{copy.keyChange}</button>
      </SettingsRow>
    );
  }
  return (
    <div id="settings-subtitle-key">
      <SettingsRow title={copy.keyTitle} subtitle={copy.keySubtitle} stack>
        <SubtitleKeyField language={language} />
      </SettingsRow>
    </div>
  );
}

/** 「更多」：平时用不到的收在一起。 */
export function SubtitleMore({ language, yamnetCached }: { language: LanguageCode; yamnetCached: boolean | null }) {
  const copy = subtitleCopy(language);
  const settings = useSubtitleSettings();
  const [open, setOpen] = useState(false);
  const bodyRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (bodyRef.current) bodyRef.current.inert = !open;
  }, [open]);
  const custom = [customReady(settings.customAsr) ? copy.asrGroup : "", customReady(settings.customMt) ? copy.mtGroup : ""].filter(Boolean).join(" / ");
  return (
    <div className="subtitle-more">
      <button type="button" className="settings-row subtitle-more-head" aria-expanded={open} onClick={() => setOpen((value) => !value)}>
        <span className="settings-row-copy">
          <strong>{copy.moreTitle}</strong>
          <span>{custom !== "" ? copy.advancedInUse(custom) : copy.moreSubtitle}</span>
        </span>
        <ChevronIcon direction="down" size={18} />
      </button>
      <div ref={bodyRef} className="subtitle-advanced-body" data-open={open}>
        <div className="subtitle-advanced-inner">
          <SettingsRow title={copy.testTitle} subtitle={copy.testSubtitle} stack>
            <SubtitleTestField language={language} />
          </SettingsRow>
          <SettingsRow title={copy.spendTitle} subtitle={copy.spendSubtitle} stack>
            <SubtitleSpending language={language} />
          </SettingsRow>
          <SettingsRow title={copy.modelsTitle} subtitle={copy.modelsSubtitle} stack>
            <SubtitleModels language={language} />
          </SettingsRow>
          <SettingsRow title={copy.advancedTitle} subtitle={custom !== "" ? copy.advancedInUse(custom) : copy.advancedSubtitle} stack>
            <SubtitleAdvanced language={language} />
          </SettingsRow>
          <SettingsRow title={copy.modelTitle} subtitle={copy.modelSubtitle(Math.round(YAMNET_DOWNLOAD_BYTES / 1e6))}>
            <span className="subtitle-model-state">{yamnetCached ? copy.modelCached : copy.modelNotCached}</span>
          </SettingsRow>
        </div>
      </div>
    </div>
  );
}

type CheckState = { kind: "idle" } | { kind: "checking" } | { kind: "done"; ok: boolean; text: string; detail?: string[] };

function SubtitleKeyField({ language }: { language: LanguageCode }) {
  const copy = subtitleCopy(language);
  const settings = useSubtitleSettings();
  const [draft, setDraft] = useState(settings.apiKey);
  const [check, setCheck] = useState<CheckState>({ kind: "idle" });
  const [reveal, setReveal] = useState(false);

  useEffect(() => {
    setDraft(settings.apiKey);
  }, [settings.apiKey]);

  async function runCheck() {
    const key = normalizeKey(draft);
    if (key !== draft) setDraft(key);
    updateSubtitleSettings({ apiKey: key });
    if (key === "") {
      setCheck({ kind: "done", ok: false, text: copy.keyEmpty });
      return;
    }
    setCheck({ kind: "checking" });
    try {
      const { checkKey } = await import("./engine/subtitleEngine");
      const result = await checkKey(key);
      if (result.ok) {
        setCheck({ kind: "done", ok: true, text: copy.keyOk(result.ms) });
      } else {
        const text = result.reason === "international"
          ? copy.keyInternational
          : result.reason === "invalid"
            ? copy.keyInvalid
            : result.reason === "masked"
              ? copy.keyMasked
              : result.reason === "chars"
                ? copy.keyChars
                : result.reason === "network"
                  ? copy.keyNetwork
                  : result.reason === "empty" ? copy.keyEmpty : copy.keyHttp(`HTTP ${result.status ?? "?"}`);
        // 服务器拒绝时原样显示它的话和 key 的形状，手机上看不见密码框里粘进去的是什么，靠这个对照控制台。
        const detail: string[] = [];
        if (result.status != null) detail.push(copy.keyServer(result.status, result.detail ?? ""));
        else if (result.reason === "network" && result.detail) detail.push(result.detail);
        if (result.reason === "invalid") {
          const shape = keyShape(key);
          detail.push(copy.keyShape(shape.length, shape.head, shape.tail));
        }
        setCheck({ kind: "done", ok: false, text, detail });
      }
    } catch (error) {
      setCheck({ kind: "done", ok: false, text: copy.keyHttp((error as Error).message) });
    }
  }

  return (
    <div className="subtitle-key">
      <div className="subtitle-key-row">
        <input
          className="subtitle-key-input"
          type={reveal ? "text" : "password"}
          autoComplete="off"
          autoCapitalize="none"
          autoCorrect="off"
          spellCheck={false}
          inputMode="text"
          placeholder={copy.keyPlaceholder}
          value={draft}
          onChange={(event) => {
            setDraft(event.target.value);
            setCheck({ kind: "idle" });
          }}
          onBlur={() => updateSubtitleSettings({ apiKey: normalizeKey(draft) })}
        />
        <button type="button" className="subtitle-key-reveal" aria-pressed={reveal} onClick={() => setReveal((value) => !value)}>
          {reveal ? copy.keyHide : copy.keyReveal}
        </button>
        <button type="button" className="settings-button" disabled={check.kind === "checking"} onClick={() => void runCheck()}>
          {check.kind === "checking" ? copy.checking : copy.check}
        </button>
      </div>
      <div className="subtitle-key-foot">
        {check.kind === "done" ? (
          <div className={check.ok ? "ok" : "bad"}>
            <span>{check.text}</span>
            {check.detail?.map((line) => <small key={line}>{line}</small>)}
          </div>
        ) : <span />}
        <a href={KEY_URL} target="_blank" rel="noreferrer">{copy.keyGet}</a>
      </div>
    </div>
  );
}

/** 音乐识别模型缓存了没有（设置页显示）。 */
export function useYamnetCached(enabled: boolean): boolean | null {
  const [cached, setCached] = useState<boolean | null>(null);
  useEffect(() => {
    if (!enabled) return;
    let alive = true;
    // 只查 Cache Storage，不下载任何东西；查询函数很小，但在引擎 chunk 里，所以这里自己查。
    (async () => {
      try {
        const cache = await caches.open(YAMNET_CACHE);
        const hit = (await cache.match(YAMNET_BUILDS[pickYamnetVariant()].wasm.url)) != null && (await cache.match(YAMNET_MODEL.url)) != null;
        if (alive) setCached(hit);
      } catch {
        if (alive) setCached(false);
      }
    })();
    return () => {
      alive = false;
    };
  }, [enabled]);
  return cached;
}

type TestState = { kind: "idle" } | { kind: "running" } | { kind: "done"; ok: boolean; rows: { label: string; text: string }[]; detail?: string };

/**
 * 「测试」（spec 第 8 节）：用内置的 6 秒日语按现在的设置跑一遍转写和翻译，显示结果和耗时。
 * 走的是实际会用的服务（硅基流动或高级里的自定义），key、余额、网络、自定义接口填没填对，一次都能看出来。
 */
function SubtitleTestField({ language }: { language: LanguageCode }) {
  const copy = subtitleCopy(language);
  const settings = useSubtitleSettings();
  const [state, setState] = useState<TestState>({ kind: "idle" });
  const seconds = (ms: number | null | undefined) => (ms == null ? "—" : (ms / 1000).toFixed(1));

  async function run() {
    const { asr, mt } = resolveProviders(settings);
    if (asr == null || mt == null) {
      setState({ kind: "done", ok: false, rows: [{ label: "", text: copy.needKey }] });
      return;
    }
    setState({ kind: "running" });
    try {
      const { runSelfTest } = await import("./engine/subtitleEngine");
      const result = await runSelfTest(asr, mt);
      if (result.ok) {
        setState({
          kind: "done",
          ok: true,
          rows: [
            { label: copy.testJa(seconds(result.asrMs)), text: result.ja },
            { label: copy.testZh(seconds(result.ttftMs), seconds(result.totalMs)), text: result.zh },
          ],
        });
        return;
      }
      const reason = result.stage === "asr" && result.detail === ""
        ? copy.testEmpty
        : result.status === 401 || result.status === 403
          ? copy.testKey
          : result.status === 402
            ? copy.testBalance
            : result.network
              ? copy.testNetwork
              : null;
      const rows = result.ja != null ? [{ label: copy.testJa(seconds(result.asrMs)), text: result.ja }] : [];
      rows.push({ label: copy.testStage[result.stage], text: reason ?? result.detail });
      setState({ kind: "done", ok: false, rows, detail: reason != null && result.detail !== "" ? result.detail : undefined });
    } catch (error) {
      setState({ kind: "done", ok: false, rows: [{ label: copy.testStage.audio, text: (error as Error).message }] });
    }
  }

  return (
    <div className="subtitle-test">
      <button type="button" className="settings-button" disabled={state.kind === "running"} onClick={() => void run()}>
        {state.kind === "running" ? copy.testRunning : copy.testRun}
      </button>
      {state.kind === "done" ? (
        <div className={`subtitle-test-result ${state.ok ? "ok" : "bad"}`}>
          {state.rows.map((row) => (
            <p key={row.label + row.text}>
              {row.label ? <small>{row.label}</small> : null}
              <span>{row.text}</span>
            </p>
          ))}
          {state.detail ? <small className="subtitle-test-detail">{state.detail}</small> : null}
        </div>
      ) : null}
    </div>
  );
}

const EMPTY_ENDPOINT: CustomEndpoint = { baseUrl: "", apiKey: "", model: "" };

/**
 * 「高级：自定义」（spec 第 8 节，默认收起）：转写、翻译各填一家 OpenAI 兼容接口的 Base URL、key、模型，填了就替换默认的硅基流动。
 * 给注册不了硅基流动的海外用户（Groq）和想换模型的人。
 */
function SubtitleAdvanced({ language }: { language: LanguageCode }) {
  const copy = subtitleCopy(language);
  const [open, setOpen] = useState(false);
  const bodyRef = useRef<HTMLDivElement>(null);
  // 收起时整块不可聚焦、读屏也跳过（React 18 没有 inert 这个属性，直接设到元素上）。
  useEffect(() => {
    if (bodyRef.current) bodyRef.current.inert = !open;
  }, [open]);
  return (
    <div className="subtitle-advanced">
      <button type="button" className="subtitle-advanced-toggle" aria-expanded={open} onClick={() => setOpen((value) => !value)}>
        {open ? copy.advancedHide : copy.advancedShow}
      </button>
      <div ref={bodyRef} className="subtitle-advanced-body" data-open={open}>
        <div className="subtitle-advanced-inner">
          <EndpointFields language={language} which="asr" />
          <EndpointFields language={language} which="mt" />
          <p className="subtitle-advanced-note">{copy.advancedNote}</p>
        </div>
      </div>
    </div>
  );
}

type EndpointCheckState = { kind: "idle" } | { kind: "checking" } | { kind: "done"; ok: boolean; text: string };

function EndpointFields({ language, which }: { language: LanguageCode; which: "asr" | "mt" }) {
  const copy = subtitleCopy(language);
  const settings = useSubtitleSettings();
  const saved = which === "asr" ? settings.customAsr : settings.customMt;
  const [draft, setDraft] = useState<CustomEndpoint>(saved);
  const [check, setCheck] = useState<EndpointCheckState>({ kind: "idle" });
  const [reveal, setReveal] = useState(false);

  useEffect(() => {
    setDraft(saved);
  }, [saved]);

  const clean = (value: CustomEndpoint): CustomEndpoint => ({ baseUrl: normalizeBaseUrl(value.baseUrl), apiKey: normalizeKey(value.apiKey), model: value.model.trim() });
  const save = (value: CustomEndpoint) => updateSubtitleSettings(which === "asr" ? { customAsr: clean(value) } : { customMt: clean(value) });
  const edit = (patch: Partial<CustomEndpoint>) => {
    setDraft((value) => ({ ...value, ...patch }));
    setCheck({ kind: "idle" });
  };

  async function runCheck() {
    const value = clean(draft);
    setDraft(value);
    save(value);
    if (!customReady(value)) {
      setCheck({ kind: "done", ok: false, text: copy.endpointIncomplete });
      return;
    }
    setCheck({ kind: "checking" });
    try {
      const { checkEndpoint } = await import("./engine/subtitleEngine");
      const result = await checkEndpoint({ custom: true, ...value });
      setCheck(
        result.ok
          ? { kind: "done", ok: true, text: copy.endpointOk(result.ms) }
          : { kind: "done", ok: false, text: result.reason === "network" ? copy.endpointNetwork : copy.endpointHttp(result.status ?? 0, result.detail ?? "") },
      );
    } catch (error) {
      setCheck({ kind: "done", ok: false, text: (error as Error).message });
    }
  }

  const inUse = customReady(saved);
  const id = `subtitle-${which}`;
  return (
    <fieldset className="subtitle-endpoint">
      <legend>
        {which === "asr" ? copy.asrGroup : copy.mtGroup}
        <span className={`subtitle-endpoint-state ${inUse ? "on" : ""}`}>{inUse ? copy.endpointInUse : copy.endpointDefault}</span>
      </legend>
      <label htmlFor={`${id}-url`}>{copy.baseUrl}</label>
      <input
        id={`${id}-url`}
        className="subtitle-key-input"
        type="url"
        inputMode="url"
        autoComplete="off"
        autoCapitalize="none"
        autoCorrect="off"
        spellCheck={false}
        placeholder="https://api.groq.com/openai/v1"
        value={draft.baseUrl}
        onChange={(event) => edit({ baseUrl: event.target.value })}
        onBlur={() => save(draft)}
      />
      <label htmlFor={`${id}-key`}>{copy.endpointKey}</label>
      <div className="subtitle-key-row">
        <input
          id={`${id}-key`}
          className="subtitle-key-input"
          type={reveal ? "text" : "password"}
          autoComplete="off"
          autoCapitalize="none"
          autoCorrect="off"
          spellCheck={false}
          value={draft.apiKey}
          onChange={(event) => edit({ apiKey: event.target.value })}
          onBlur={() => save(draft)}
        />
        <button type="button" className="subtitle-key-reveal" aria-pressed={reveal} onClick={() => setReveal((value) => !value)}>
          {reveal ? copy.keyHide : copy.keyReveal}
        </button>
      </div>
      <label htmlFor={`${id}-model`}>{copy.model}</label>
      <input
        id={`${id}-model`}
        className="subtitle-key-input"
        autoComplete="off"
        autoCapitalize="none"
        autoCorrect="off"
        spellCheck={false}
        placeholder={which === "asr" ? "whisper-large-v3-turbo" : "qwen/qwen3.8-27b"}
        value={draft.model}
        onChange={(event) => edit({ model: event.target.value })}
        onBlur={() => save(draft)}
      />
      <p className="subtitle-endpoint-hint">{which === "asr" ? copy.asrHint : copy.mtHint}</p>
      <div className="subtitle-endpoint-actions">
        <button type="button" className="settings-button" disabled={check.kind === "checking"} onClick={() => void runCheck()}>
          {check.kind === "checking" ? copy.checking : copy.check}
        </button>
        {draft.baseUrl || draft.apiKey || draft.model ? (
          <button
            type="button"
            className="subtitle-key-reveal"
            onClick={() => {
              setDraft(EMPTY_ENDPOINT);
              save(EMPTY_ENDPOINT);
              setCheck({ kind: "idle" });
            }}
          >
            {copy.endpointClear}
          </button>
        ) : null}
        {check.kind === "done" ? <span className={check.ok ? "ok" : "bad"}>{check.text}</span> : null}
      </div>
    </fieldset>
  );
}

const SF_CONSOLE_URL = "https://cloud.siliconflow.cn/";

/**
 * 「花了多少」：这台设备上字幕用掉的转写秒数和翻译 tokens，按硅基流动的公开价格估算（见 usage.ts）。
 * 硅基流动查余额的接口已经停用，只能自己记，以控制台账单为准。
 */
function SubtitleSpending({ language }: { language: LanguageCode }) {
  const copy = subtitleCopy(language);
  const usage = useUsage();
  const [confirming, setConfirming] = useState(false);
  useEffect(() => {
    if (!confirming) return;
    const timer = window.setTimeout(() => setConfirming(false), 4000);
    return () => window.clearTimeout(timer);
  }, [confirming]);

  const zh = language === "zh-CN" || language === "zh-TW";
  const yuan = formatYuan;
  const minutes = (seconds: number) => (seconds / 60).toFixed(seconds < 600 ? 1 : 0);
  const tokens = (count: number) =>
    zh ? (count >= 10_000 ? `${(count / 10_000).toFixed(1)} ${language === "zh-TW" ? "萬" : "万"}` : String(count)) : count >= 1000 ? `${(count / 1000).toFixed(1)}k` : String(count);
  const since = usage.since == null
    ? ""
    : new Date(usage.since).toLocaleDateString(language === "zh-TW" ? "zh-TW" : zh ? "zh-CN" : "en", { month: "short", day: "numeric" });
  const used = usage.total.yuan > 0 || usage.total.customAsrSec > 0 || usage.total.customTok > 0;
  const month = usage.thisMonth;

  return (
    <div className="subtitle-spend">
      {used ? (
        <>
          <p className="subtitle-spend-main">
            <strong>{copy.spendMonth(yuan(month.yuan))}</strong>
            <span>{copy.spendTotal(yuan(usage.total.yuan), since)}</span>
          </p>
          <small>{copy.spendDetail(minutes(month.asrSec), tokens(month.inTok + month.outTok))}</small>
          {month.customAsrSec > 0 || month.customTok > 0 ? (
            <small>{copy.spendCustom(minutes(month.customAsrSec), tokens(month.customTok))}</small>
          ) : null}
        </>
      ) : (
        <p className="subtitle-spend-main">
          <span>{copy.spendNone}</span>
        </p>
      )}
      <div className="subtitle-spend-actions">
        <a href={SF_CONSOLE_URL} target="_blank" rel="noreferrer">{copy.spendBills}</a>
        {used ? (
          <button
            type="button"
            className="subtitle-key-reveal"
            onClick={() => {
              if (!confirming) {
                setConfirming(true);
                return;
              }
              resetUsage();
              setConfirming(false);
            }}
          >
            {confirming ? copy.spendResetConfirm : copy.spendReset}
          </button>
        ) : null}
      </div>
    </div>
  );
}

/** 「用到的模型」：转写、翻译现在用哪家哪个模型（跟着高级里的自定义变），音乐识别在本机跑。 */
function SubtitleModels({ language }: { language: LanguageCode }) {
  const copy = subtitleCopy(language);
  const settings = useSubtitleSettings();
  const where = (endpoint: CustomEndpoint) => {
    try {
      return copy.modelCustom(new URL(normalizeBaseUrl(endpoint.baseUrl)).host);
    } catch {
      return copy.modelCustom(normalizeBaseUrl(endpoint.baseUrl));
    }
  };
  const rows = [
    { label: copy.modelAsr, model: customReady(settings.customAsr) ? settings.customAsr.model.trim() : ASR_MODEL, by: customReady(settings.customAsr) ? where(settings.customAsr) : copy.modelSf },
    { label: copy.modelMt, model: customReady(settings.customMt) ? settings.customMt.model.trim() : MT_MODEL, by: customReady(settings.customMt) ? where(settings.customMt) : copy.modelSf },
    { label: copy.modelMusic, model: "YAMNet", by: copy.modelLocal },
  ];
  return (
    <dl className="subtitle-models">
      {rows.map((row) => (
        <div key={row.label}>
          <dt>{row.label}</dt>
          <dd>
            <code>{row.model}</code>
            <span>{row.by}</span>
          </dd>
        </div>
      ))}
    </dl>
  );
}
