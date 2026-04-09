# Gemini Live API Provider Integration

**Date:** 2026-04-09
**Status:** Approved

## Goal

Add Google Gemini Live API as a selectable voice conversation provider alongside the existing OpenAI Realtime API. The two providers share a common protocol so the rest of the application is provider-agnostic.

## Architecture: Provider Protocol

### Registry

A provider registry in `tutor.util.provider` maps provider keywords to implementation maps. Each provider module self-registers on load.

```clojure
(defonce registry (atom {}))

(defn register! [provider-key impl]
  (swap! registry assoc provider-key impl))
```

Each provider implements three functions:

- `connect [config]` — establishes connection, dispatches `:session/connected` or `:session/error`
- `send [conn event]` — translates a canonical event to wire format and sends it
- `disconnect [conn]` — tears down connection and releases resources

### Model-to-Provider Mapping

```clojure
(defn model->provider [model]
  (cond
    (str/starts-with? model "gpt-")    :openai
    (str/starts-with? model "gemini-") :gemini
    :else                              :openai))
```

### Canonical Events

**Inbound (provider → app):**

| Event | Payload |
|---|---|
| `:session/connected` | `[conn]` — opaque connection map |
| `:session/error` | `[message]` |
| `:speech-started` | — |
| `:speech-stopped` | — |
| `:response-started` | — |
| `:transcript-delta` | `[delta]` — partial assistant text |
| `:user-transcript` | `[transcript]` — completed user speech text |
| `:response-done` | `[tool-calls]` — vec of `{:name :call-id :args}`, may be empty |

**Outbound (app → provider):**

| Event | Payload |
|---|---|
| `:tool-result` | `{:call-id "..." :output {...}}` |
| `:response-create` | — |

### Re-frame Effects

Three provider-agnostic effects registered in `util/provider.cljs`:

- `:session/connect` — looks up provider from config, calls `(:connect impl config)`
- `:session/send` — calls `(:send impl conn event)`
- `:session/disconnect` — calls `(:disconnect impl conn)`

### Session State

```clojure
{:status :connected
 :provider :openai  ;; or :gemini
 :conn {}           ;; opaque, provider-specific
 :error nil}
```

Only `:status`, `:provider`, and `:error` are accessed outside provider code. `:conn` is opaque.

## Data Model Changes

### Global State

```clojure
:global {:openai-api-key nil    ;; renamed from :api-key
         :google-api-key nil    ;; new
         :voice "verse"
         :model "gpt-realtime"
         :active-profile-id nil}
```

### Profile

Add `:google-api-key nil` to `default-profile`. Rename `:api-key` to `:openai-api-key`.

No migration — users re-enter keys.

### API Key Resolution

```clojure
(let [provider (model->provider model)
      api-key (case provider
                :openai (or (:openai-api-key profile) (get-in db [:global :openai-api-key]))
                :gemini (or (:google-api-key profile) (get-in db [:global :google-api-key])))]
  ...)
```

## Model & Voice Options

### Models

```clojure
[["gpt-realtime"                            "gpt-realtime — smartest, GA"           :openai]
 ["gpt-realtime-mini"                       "gpt-realtime-mini — fast & cheap"      :openai]
 ["gemini-3.1-flash-live-preview"           "Gemini 3.1 Flash Live — fast & cheap"  :gemini]
 ["gemini-2.5-flash-native-audio-preview"   "Gemini 2.5 Flash — rich audio"         :gemini]]
```

The deprecated `gpt-4o-realtime-preview-2024-12-17` is removed.

### Voices

Provider-specific voice lists. When the selected model's provider doesn't match the current voice, fall back to the provider's default.

- **OpenAI voices:** alloy, ash, ballad, coral, echo, sage, shimmer, verse, marin, cedar. Default: verse.
- **Gemini voices:** Puck, Charon, Kore, Fenrir, Aoede. Default: Aoede.

The voice dropdown in settings filters to show only voices for the currently selected model's provider.

## OpenAI Provider (`fx/openai.cljs`)

Direct port of current `fx/rtc.cljs` logic:

- `connect`: fetch ephemeral token → `RTCPeerConnection` → data channel → SDP exchange
- `send`: translate canonical events to OpenAI wire format, send over data channel
- `disconnect`: close data channel, stop audio tracks, close peer connection

Wire format translations in `send`:

| Canonical | OpenAI wire |
|---|---|
| `:tool-result` | `{:type "conversation.item.create" :item {:type "function_call_output" :call_id id :output json}}` |
| `:response-create` | `{:type "response.create"}` |

Event normalization from OpenAI server events to canonical events is done inside the `onmessage` handler before dispatching to re-frame.

## Gemini Provider (`fx/gemini.cljs`)

### Connection Flow

1. Open WebSocket to `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key={api-key}`
2. Send setup message:
   ```clojure
   {:setup {:model model
            :generationConfig {:responseModalities ["AUDIO"]
                               :speechConfig {:voiceConfig {:prebuiltVoiceConfig {:voiceName voice}}}}
            :systemInstruction {:parts [{:text instructions}]}
            :tools [{:functionDeclarations [...]}]
            :contextWindowCompression {:slidingWindow {}}
            :sessionResumption {:handle previous-handle-or-nil}
            :historyConfig {:initialHistoryInClientContent has-history?}}}
   ```
3. If history injection is enabled, send `clientContent` with prior conversation summary
4. On `setupComplete`, capture mic via `getUserMedia` + `AudioWorklet`
5. Stream PCM audio chunks over WebSocket as `realtimeInput` messages
6. Dispatch `:session/connected` with connection map

### Audio Pipeline

**Mic capture:**
- `getUserMedia({audio: true})` → `AudioContext` (16kHz sample rate)
- `AudioWorkletNode` running `pcm-processor` from `resources/public/js/pcm-processor.js`
- Worklet emits Float32 chunks → convert to 16-bit PCM → base64 → send as `realtimeInput.mediaChunks`

**Playback:**
- Receive `serverContent` with `inlineData` base64 PCM at 24kHz
- Decode → Float32Array → queue into playback buffer
- Play through `AudioContext` with scheduled `AudioBufferSourceNode` chain

**AudioWorklet processor** (`resources/public/js/pcm-processor.js`):
```js
class PcmProcessor extends AudioWorkletProcessor {
  process(inputs) {
    const input = inputs[0][0];
    if (input) this.port.postMessage(input);
    return true;
  }
}
registerProcessor('pcm-processor', PcmProcessor);
```

### Session Management

**Context window compression:** Enabled by default via `contextWindowCompression.slidingWindow`. Makes sessions effectively unlimited.

**Session resumption:** Store the latest resumption handle (from `sessionResumptionUpdate` messages) in an atom. On WebSocket close, auto-reconnect using the stored handle. Handles are valid for 2 hours.

**Reconnection strategy:**
- On `onclose`: if resumption handle exists and < 2 hours old, reconnect transparently with the handle
- If no valid handle: reconnect with history injection using the last conversation summary
- If reconnection fails: dispatch `:session/error`

The app does not need to know about reconnections — they happen inside the provider.

### Event Normalization

| Gemini message | Canonical event |
|---|---|
| `setupComplete` | `:session/connected` |
| `serverContent` with text parts | `:transcript-delta` |
| `serverContent` with audio `inlineData` | Queued to audio playback buffer (no event) |
| `serverContent.turnComplete` | `:response-done` with empty tool-calls |
| `toolCall` with function calls | `:response-done` with parsed tool-calls |
| `sessionResumptionUpdate` | Store handle internally (no event) |
| Connection error / close | `:session/error` (if reconnection fails) |

### Tool Format Translation

OpenAI tool definitions → Gemini format (in `util/provider.cljs`):

```clojure
;; Input (current format):
{:type "function" :name "board_write" :description "..." :parameters {...}}

;; Output (Gemini format):
{:name "board_write" :description "..." :parameters {...}}
;; Wrapped in: {:functionDeclarations [tool1 tool2 ...]}
```

Wire format translations in `send`:

| Canonical | Gemini wire |
|---|---|
| `:tool-result` | `{:toolResponse {:functionResponses [{:id call-id :response output}]}}` |
| `:response-create` | No-op — Gemini auto-generates after tool responses |

## Settings UI Changes

### Global Settings

- "OpenAI API Key" field (renamed from "API Key")
- "Google API Key" field (new)
- "Default Voice" dropdown — filters by provider of selected model
- "Default Model" dropdown — shows all models grouped by provider

### Profile Settings

- "OpenAI API Key Override" field (renamed)
- "Google API Key Override" field (new)
- "Model Override" dropdown — same grouped list
- "Voice Override" dropdown — filters by provider

### Setup Flow

Initial setup accepts either an OpenAI or Google API key (at least one required). Model selection determines which key is needed.

## File Changes

### New Files

| File | Purpose |
|---|---|
| `src/main/tutor/util/provider.cljs` | Provider registry, `model->provider`, `register!`, tool format translation, voice mapping, re-frame effect registration |
| `src/main/tutor/fx/openai.cljs` | OpenAI Realtime API provider (WebRTC) |
| `src/main/tutor/fx/gemini.cljs` | Gemini Live API provider (WebSocket + AudioWorklet) |
| `resources/public/js/pcm-processor.js` | AudioWorklet PCM capture processor |

### Deleted Files

| File | Reason |
|---|---|
| `src/main/tutor/fx/rtc.cljs` | Replaced by `fx/openai.cljs` |

### Modified Files

| File | Changes |
|---|---|
| `db.cljs` | Rename `api-key` → `openai-api-key`, add `google-api-key` (global + profile) |
| `events.cljs` | `:connect` builds canonical config, uses `:session/connect`. `:disconnect` uses `:session/disconnect`. `send-tool-result` uses `:session/send`. All `:rtc/*` events → `:session/*`. Update requires. |
| `settings.cljs` | Two API key fields, expanded model dropdown with provider grouping, filtered voice dropdown, remove deprecated model |
| `subs.cljs` | Update key names, add provider-aware API key sub |
| `views/setup.cljs` | Accept either provider's API key |
| `core.cljs` | Require `fx/openai` and `fx/gemini` so they self-register |

### Unchanged Files

| File | Why |
|---|---|
| `views/conversation.cljs` | Uses provider-agnostic subscriptions |
| `views/blackboard.cljs` | No connection to provider |
| `views/vocab.cljs` | No connection to provider |
| `views/profile_selector.cljs` | No connection to provider |
| `util/tools.cljs` | Canonical tool definitions |
| `util/prompt.cljs` | Builds prompt text |
| `util/srs.cljs` | Pure SRS logic |
| `fx/idb.cljs` | IndexedDB persistence |
| `fx/storage.cljs` | localStorage persistence |
