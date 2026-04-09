# Gemini Provider Integration — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add Google Gemini Live API as a selectable voice provider behind a shared provider protocol, so the rest of the app is provider-agnostic.

**Architecture:** Provider registry in `util/provider.cljs` maps provider keywords to `{:connect :send :disconnect}` function maps. Each provider self-registers on load. The `:connect` event builds a canonical config and dispatches to `:session/connect`; the provider translates to its wire format internally. Gemini uses WebSocket + AudioWorklet; OpenAI keeps its existing WebRTC path.

**Tech Stack:** ClojureScript, re-frame, shadow-cljs, WebSocket API, Web Audio API / AudioWorklet, Google Gemini Live API

**Spec:** `docs/superpowers/specs/2026-04-09-gemini-provider-integration-design.md`

---

### Task 1: Provider Utilities (`util/provider.cljs`)

Pure functions and registry — the foundation everything else builds on. Fully testable.

**Files:**
- Create: `src/main/tutor/util/provider.cljs`
- Create: `src/test/tutor/util/provider_test.cljs`

- [ ] **Step 1: Write failing tests for `model->provider`**

```clojure
(ns tutor.util.provider-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [tutor.util.provider :as provider]))

(deftest test-model->provider
  (testing "OpenAI models"
    (is (= :openai (provider/model->provider "gpt-realtime")))
    (is (= :openai (provider/model->provider "gpt-realtime-mini"))))
  (testing "Gemini models"
    (is (= :gemini (provider/model->provider "gemini-3.1-flash-live-preview")))
    (is (= :gemini (provider/model->provider "gemini-2.5-flash-native-audio-preview"))))
  (testing "Unknown defaults to openai"
    (is (= :openai (provider/model->provider "unknown-model")))))
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `npx shadow-cljs compile test && node target/test/test.js`
Expected: FAIL — `provider` ns not found

- [ ] **Step 3: Implement `util/provider.cljs` with registry and `model->provider`**

```clojure
(ns tutor.util.provider
  (:require [clojure.string :as str]
            [re-frame.core :as rf]))

;; -- Provider registry --

(defonce registry (atom {}))

(defn register! [provider-key impl]
  (swap! registry assoc provider-key impl))

(defn get-provider [provider-key]
  (get @registry provider-key))

;; -- Model → provider mapping --

(defn model->provider [model]
  (cond
    (str/starts-with? model "gemini-") :gemini
    :else                              :openai))

;; -- Model options --
;; [model-id display-label provider-key]

(def model-options
  [["gpt-realtime"                          "gpt-realtime — smartest, GA"          :openai]
   ["gpt-realtime-mini"                     "gpt-realtime-mini — fast & cheap"     :openai]
   ["gemini-3.1-flash-live-preview"         "Gemini 3.1 Flash Live — fast & cheap" :gemini]
   ["gemini-2.5-flash-native-audio-preview" "Gemini 2.5 Flash — rich audio"        :gemini]])

;; -- Voice options per provider --

(def voices
  {:openai ["alloy" "ash" "ballad" "coral" "echo" "sage" "shimmer" "verse" "marin" "cedar"]
   :gemini ["Puck" "Charon" "Kore" "Fenrir" "Aoede"]})

(def default-voice
  {:openai "verse"
   :gemini "Aoede"})

(defn voices-for-model [model]
  (get voices (model->provider model)))

(defn default-voice-for-model [model]
  (get default-voice (model->provider model)))

;; -- Tool format translation --

(defn tools->gemini-format [tools]
  {:functionDeclarations
   (mapv (fn [{:keys [name description parameters]}]
           {:name name :description description :parameters parameters})
         tools)})

;; -- Re-frame effects --
;; These dispatch to the registered provider implementation.

(rf/reg-fx
 :session/connect
 (fn [{:keys [provider] :as config}]
   (if-let [impl (get-provider provider)]
     ((:connect impl) config)
     (rf/dispatch [:session/error (str "Unknown provider: " provider)]))))

(rf/reg-fx
 :session/send
 (fn [{:keys [provider conn event]}]
   (when-let [impl (get-provider provider)]
     ((:send impl) conn event))))

(rf/reg-fx
 :session/disconnect
 (fn [{:keys [provider conn]}]
   (when-let [impl (get-provider provider)]
     ((:disconnect impl) conn))))
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `npx shadow-cljs compile test && node target/test/test.js`
Expected: `model->provider` tests PASS

- [ ] **Step 5: Write failing tests for tool format translation**

Add to `provider_test.cljs`:

```clojure
(deftest test-tools->gemini-format
  (testing "Converts OpenAI tool format to Gemini functionDeclarations"
    (let [tools [{:type "function"
                  :name "board_write"
                  :description "Write to board"
                  :parameters {:type "object"
                               :properties {:content {:type "string"}}
                               :required ["content"]}}]
          result (provider/tools->gemini-format tools)]
      (is (= 1 (count (:functionDeclarations result))))
      (is (= "board_write" (-> result :functionDeclarations first :name)))
      (is (nil? (-> result :functionDeclarations first :type))
          "Should strip :type from tool definitions"))))

(deftest test-voices-for-model
  (testing "Returns OpenAI voices for OpenAI models"
    (is (some #(= "verse" %) (provider/voices-for-model "gpt-realtime"))))
  (testing "Returns Gemini voices for Gemini models"
    (is (some #(= "Aoede" %) (provider/voices-for-model "gemini-3.1-flash-live-preview")))))

(deftest test-default-voice-for-model
  (testing "OpenAI default"
    (is (= "verse" (provider/default-voice-for-model "gpt-realtime"))))
  (testing "Gemini default"
    (is (= "Aoede" (provider/default-voice-for-model "gemini-3.1-flash-live-preview")))))
```

- [ ] **Step 6: Run tests — should pass immediately since implementation is already there**

Run: `npx shadow-cljs compile test && node target/test/test.js`
Expected: All PASS

- [ ] **Step 7: Commit**

```bash
git add src/main/tutor/util/provider.cljs src/test/tutor/util/provider_test.cljs
git commit -m "feat: add provider registry, model mapping, and tool translation"
```

---

### Task 2: OpenAI Provider (`fx/openai.cljs`)

Move existing `rtc.cljs` into the provider protocol. Same logic, new shape.

**Files:**
- Create: `src/main/tutor/fx/openai.cljs`
- Delete: `src/main/tutor/fx/rtc.cljs`

- [ ] **Step 1: Create `fx/openai.cljs` — port from `rtc.cljs` with provider registration**

```clojure
(ns tutor.fx.openai
  (:require [re-frame.core :as rf]
            [tutor.util.provider :as provider]))

(defn- check-response [response]
  (if (.-ok response)
    response
    (-> (.text response)
        (.then (fn [body]
                 (throw (js/Error. (str "API " (.-status response) ": " body))))))))

(defn- fetch-ephemeral-token [api-key model voice]
  (-> (js/fetch "https://api.openai.com/v1/realtime/sessions"
                #js {:method "POST"
                     :headers #js {"Authorization" (str "Bearer " api-key)
                                   "Content-Type" "application/json"}
                     :body (js/JSON.stringify
                            (clj->js {:model model
                                      :voice (or voice "verse")}))})
      (.then check-response)
      (.then #(.json %))
      (.then (fn [^js data] (.. data -client_secret -value)))))

(defn- normalize-server-event
  "Translate OpenAI server event to canonical event dispatch."
  [event]
  (case (:type event)
    "session.created"                     [:session/ready event]
    "session.updated"                     [:session/ready event]
    "input_audio_buffer.speech_started"   [:speech-started]
    "input_audio_buffer.speech_stopped"   [:speech-stopped]
    "response.created"                    [:response-started]
    "response.audio_transcript.delta"     [:transcript-delta event]
    "conversation.item.input_audio_transcription.completed" [:user-transcript event]
    "response.done"                       [:response-done event]
    "error"                               [:session/error (get-in event [:error :message] "Unknown error")]
    nil))

(defn- translate-outbound
  "Translate canonical outbound event to OpenAI wire format."
  [event]
  (case (:type event)
    :tool-result {:type "conversation.item.create"
                  :item {:type "function_call_output"
                         :call_id (:call-id event)
                         :output (js/JSON.stringify (clj->js (:output event)))}}
    :response-create {:type "response.create"}
    nil))

(defn- setup-peer-connection [ephemeral-token session-config on-event on-connected on-error]
  (let [pc (js/RTCPeerConnection.)
        audio-el (doto (js/document.createElement "audio")
                   (set! -autoplay true))]

    ;; Remote audio from model
    (set! (.-ontrack pc)
          (fn [e] (set! (.-srcObject audio-el) (aget (.-streams e) 0))))

    ;; Local mic input
    (-> (js/navigator.mediaDevices.getUserMedia #js {:audio true})
        (.then (fn [ms]
                 (.addTrack pc (.at (.getTracks ms) 0) ms)

                 ;; Data channel for events
                 (let [dc (.createDataChannel pc "oai-events")]
                   (set! (.-onopen dc)
                         (fn [_]
                           ;; Send full session config once channel is open
                           (.send dc (js/JSON.stringify
                                      (clj->js {:type "session.update"
                                                :session session-config})))
                           (on-connected pc dc audio-el)))

                   (set! (.-onmessage dc)
                         (fn [e]
                           (let [event (js->clj (js/JSON.parse (.-data e))
                                                :keywordize-keys true)]
                             (on-event event)))))

                 ;; SDP exchange
                 (-> (.createOffer pc)
                     (.then (fn [offer]
                              (.setLocalDescription pc offer)
                              (js/fetch (str "https://api.openai.com/v1/realtime?model=" (:model session-config))
                                        #js {:method "POST"
                                             :body (.-sdp offer)
                                             :headers #js {"Authorization" (str "Bearer " ephemeral-token)
                                                           "Content-Type" "application/sdp"}})))
                     (.then check-response)
                     (.then #(.text %))
                     (.then (fn [sdp]
                              (.setRemoteDescription pc #js {:type "answer" :sdp sdp}))))))
        (.catch on-error))))

;; -- Provider implementation --

(defn connect [{:keys [api-key session-config]}]
  (-> (fetch-ephemeral-token api-key (:model session-config) (:voice session-config))
      (.then (fn [token]
               (setup-peer-connection
                token
                session-config
                (fn [event]
                  (when-let [dispatch (normalize-server-event event)]
                    (rf/dispatch dispatch)))
                (fn [pc dc audio-el]
                  (rf/dispatch [:session/connected :openai {:pc pc :dc dc :audio-el audio-el}]))
                (fn [err]
                  (rf/dispatch [:session/error (str err)])))))
      (.catch (fn [err] (rf/dispatch [:session/error (str err)])))))

(defn send-event [conn event]
  (when-let [dc (:dc conn)]
    (when-let [wire (translate-outbound event)]
      (.send dc (js/JSON.stringify (clj->js wire))))))

(defn disconnect [conn]
  (when-let [dc (:dc conn)] (.close dc))
  (when-let [audio-el (:audio-el conn)]
    (when-let [src (.-srcObject audio-el)]
      (doseq [track (.getTracks src)] (.stop track)))
    (.remove audio-el))
  (when-let [pc (:pc conn)] (.close pc)))

;; -- Register --

(provider/register! :openai {:connect    connect
                              :send       send-event
                              :disconnect disconnect})
```

- [ ] **Step 2: Delete `fx/rtc.cljs`**

```bash
git rm src/main/tutor/fx/rtc.cljs
```

- [ ] **Step 3: Verify the project compiles**

Run: `npx shadow-cljs compile app`
Expected: Will fail — `events.cljs` and `core.cljs` still reference `tutor.fx.rtc` and old event names. That's expected; we fix those in Task 5.

- [ ] **Step 4: Commit**

```bash
git add src/main/tutor/fx/openai.cljs
git commit -m "feat: create OpenAI provider implementing provider protocol

Ports rtc.cljs into the provider registry pattern with
event normalization and canonical outbound translation."
```

---

### Task 3: Gemini Provider (`fx/gemini.cljs`) + AudioWorklet

The WebSocket-based Gemini Live API provider with PCM audio pipeline.

**Files:**
- Create: `src/main/tutor/fx/gemini.cljs`
- Create: `resources/public/js/pcm-processor.js`

- [ ] **Step 1: Create the AudioWorklet processor**

```js
// resources/public/js/pcm-processor.js
class PcmProcessor extends AudioWorkletProcessor {
  process(inputs) {
    const input = inputs[0][0];
    if (input) {
      // Copy the Float32 samples and post to main thread
      this.port.postMessage(new Float32Array(input));
    }
    return true;
  }
}
registerProcessor('pcm-processor', PcmProcessor);
```

- [ ] **Step 2: Create `fx/gemini.cljs`**

```clojure
(ns tutor.fx.gemini
  (:require [re-frame.core :as rf]
            [tutor.util.provider :as provider]))

;; -- Audio encoding helpers --

(defn- float32->int16
  "Convert Float32Array [-1,1] to Int16Array."
  [float-arr]
  (let [len (.-length float-arr)
        int-arr (js/Int16Array. len)]
    (dotimes [i len]
      (let [s (Math/max -1 (Math/min 1 (aget float-arr i)))]
        (aset int-arr i (Math/round (* s 32767)))))
    int-arr))

(defn- int16->float32
  "Convert Int16Array to Float32Array [-1,1]."
  [int-arr]
  (let [len (.-length int-arr)
        float-arr (js/Float32Array. len)]
    (dotimes [i len]
      (aset float-arr i (/ (aget int-arr i) 32767.0)))
    float-arr))

(defn- array-buffer->base64 [buffer]
  (let [bytes (js/Uint8Array. buffer)
        binary (reduce (fn [s i] (str s (.fromCharCode js/String (aget bytes i))))
                       "" (range (.-length bytes)))]
    (js/btoa binary)))

(defn- base64->array-buffer [b64]
  (let [binary (js/atob b64)
        len (.-length binary)
        bytes (js/Uint8Array. len)]
    (dotimes [i len]
      (aset bytes i (.charCodeAt binary i)))
    (.-buffer bytes)))

;; -- Audio playback --

(defn- play-audio-chunk
  "Queue a PCM audio chunk for gapless playback."
  [{:keys [audio-ctx next-play-time]} pcm-data sample-rate]
  (let [float-data (int16->float32 (js/Int16Array. pcm-data))
        buffer (.createBuffer audio-ctx 1 (.-length float-data) sample-rate)
        channel (.getChannelData buffer 0)]
    (.set channel float-data)
    (let [source (.createBufferSource audio-ctx)
          now (.-currentTime audio-ctx)
          play-at (max now @next-play-time)]
      (set! (.-buffer source) buffer)
      (.connect source (.-destination audio-ctx))
      (.start source play-at)
      (reset! next-play-time (+ play-at (.-duration buffer))))))

;; -- Gemini server event normalization --

(defn- normalize-server-content
  "Extract text deltas and audio from serverContent messages."
  [msg audio-state]
  (let [parts (get-in msg [:serverContent :modelTurn :parts])
        turn-complete (get-in msg [:serverContent :turnComplete])]
    ;; Process parts for text and audio
    (doseq [part parts]
      (when-let [text (:text part)]
        (rf/dispatch [:transcript-delta {:delta text}]))
      (when-let [inline-data (:inlineData part)]
        (let [pcm-data (base64->array-buffer (:data inline-data))]
          (play-audio-chunk audio-state pcm-data 24000))))
    ;; Signal turn complete
    (when turn-complete
      (rf/dispatch [:response-done {:response {:output []}}]))))

(defn- normalize-tool-call
  "Extract tool calls from Gemini toolCall messages."
  [msg]
  (let [fn-calls (get-in msg [:toolCall :functionCalls])]
    (when (seq fn-calls)
      (rf/dispatch [:response-done
                    {:response
                     {:output
                      (mapv (fn [fc]
                              {:type "function_call"
                               :name (:name fc)
                               :call_id (:id fc)
                               :arguments (js/JSON.stringify (clj->js (:args fc)))})
                            fn-calls)}}]))))

(defn- handle-server-message [msg audio-state resumption-handle]
  (cond
    (:setupComplete msg)
    (do) ;; Setup ack — connection already dispatched after mic setup

    (:serverContent msg)
    (do
      (when (get-in msg [:serverContent :interrupted])
        ;; Model was interrupted by user speech
        nil)
      (normalize-server-content msg audio-state))

    (:toolCall msg)
    (normalize-tool-call msg)

    (:toolCallCancellation msg)
    nil ;; tool call was cancelled, no action needed

    (:sessionResumptionUpdate msg)
    (let [update (:sessionResumptionUpdate msg)]
      (when (and (:resumable update) (:newHandle update))
        (reset! resumption-handle (:newHandle update))))))

;; -- Mic capture setup --

(defn- setup-mic-capture
  "Set up AudioWorklet mic capture and return {:audio-ctx :media-stream :worklet-node}."
  [on-pcm-chunk on-error]
  (-> (let [audio-ctx (js/AudioContext. #js {:sampleRate 16000})]
        (-> (.addModule (.-audioWorklet audio-ctx) "/js/pcm-processor.js")
            (.then (fn []
                     (-> (js/navigator.mediaDevices.getUserMedia #js {:audio true})
                         (.then (fn [stream]
                                  (let [source (.createMediaStreamSource audio-ctx stream)
                                        worklet (js/AudioWorkletNode. audio-ctx "pcm-processor")]
                                    (set! (.. worklet -port -onmessage)
                                          (fn [e]
                                            (on-pcm-chunk (.-data e))))
                                    (.connect source worklet)
                                    (.connect worklet (.-destination audio-ctx))
                                    {:audio-ctx audio-ctx
                                     :media-stream stream
                                     :worklet-node worklet}))))))))
      (.catch on-error)))

;; -- Provider implementation --

(defn connect [{:keys [api-key model voice instructions tools]}]
  (let [ws-url (str "wss://generativelanguage.googleapis.com/ws/"
                    "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
                    "?key=" api-key)
        ws (js/WebSocket. ws-url)
        resumption-handle (atom nil)
        audio-state {:audio-ctx nil :next-play-time (atom 0)}
        conn-atom (atom nil)]

    (set! (.-onopen ws)
          (fn [_]
            ;; Send setup message
            (let [setup-msg {:setup
                             {:model model
                              :generationConfig
                              {:responseModalities ["AUDIO"]
                               :speechConfig
                               {:voiceConfig
                                {:prebuiltVoiceConfig
                                 {:voiceName (or voice "Aoede")}}}}
                              :systemInstruction
                              {:parts [{:text instructions}]}
                              :tools [(provider/tools->gemini-format tools)]
                              :contextWindowCompression
                              {:slidingWindow {}}
                              :sessionResumption {}}}]
              (.send ws (js/JSON.stringify (clj->js setup-msg)))

              ;; Set up mic capture after setup message sent
              (setup-mic-capture
               ;; on-pcm-chunk: encode and send to Gemini
               (fn [float32-data]
                 (when (= (.-readyState ws) 1) ;; OPEN
                   (let [int16-data (float32->int16 float32-data)
                         b64 (array-buffer->base64 (.-buffer int16-data))
                         msg {:realtimeInput
                              {:mediaChunks
                               [{:mimeType "audio/pcm;rate=16000"
                                 :data b64}]}}]
                     (.send ws (js/JSON.stringify (clj->js msg))))))
               ;; on-error
               (fn [err]
                 (rf/dispatch [:session/error (str "Mic access failed: " err)]))))))

    (set! (.-onmessage ws)
          (fn [e]
            (let [msg (js->clj (js/JSON.parse (.-data e)) :keywordize-keys true)]
              (when (:setupComplete msg)
                ;; Now that setup is ack'd, set up audio playback and dispatch connected
                (let [playback-ctx (js/AudioContext. #js {:sampleRate 24000})
                      full-audio-state {:audio-ctx playback-ctx
                                        :next-play-time (atom 0)}]
                  ;; Store audio state for use in message handler
                  (setup-mic-capture
                   (fn [float32-data]
                     (when (= (.-readyState ws) 1)
                       (let [int16-data (float32->int16 float32-data)
                             b64 (array-buffer->base64 (.-buffer int16-data))
                             msg {:realtimeInput
                                  {:mediaChunks
                                   [{:mimeType "audio/pcm;rate=16000"
                                     :data b64}]}}]
                         (.send ws (js/JSON.stringify (clj->js msg))))))
                   (fn [err]
                     (rf/dispatch [:session/error (str "Mic access failed: " err)])))
                  (let [conn {:ws ws
                              :audio-state full-audio-state
                              :resumption-handle resumption-handle
                              :mic-state (atom nil)}]
                    (reset! conn-atom conn)
                    (rf/dispatch [:session/connected :gemini conn]))))

              ;; Handle all messages (including setupComplete for the dispatch above,
              ;; and all subsequent messages)
              (when @conn-atom
                (handle-server-message msg
                                       (:audio-state @conn-atom)
                                       resumption-handle)))))

    (set! (.-onerror ws)
          (fn [_]
            (rf/dispatch [:session/error "Gemini WebSocket error"])))

    (set! (.-onclose ws)
          (fn [_]
            ;; TODO: auto-reconnect with resumption handle
            (rf/dispatch [:session/error "Gemini session ended"])))))

(defn send-event [conn event]
  (when-let [ws (:ws conn)]
    (when (= (.-readyState ws) 1) ;; OPEN
      (let [wire (case (:type event)
                   :tool-result
                   {:toolResponse
                    {:functionResponses
                     [{:id (:call-id event)
                       :response (:output event)}]}}
                   :response-create nil ;; Gemini auto-generates after tool responses
                   nil)]
        (when wire
          (.send ws (js/JSON.stringify (clj->js wire))))))))

(defn disconnect [conn]
  (when-let [ws (:ws conn)]
    (.close ws))
  (when-let [audio-state (:audio-state conn)]
    (when-let [ctx (:audio-ctx audio-state)]
      (.close ctx)))
  (when-let [mic-state (:mic-state conn)]
    (when-let [ms @mic-state]
      (when-let [stream (:media-stream ms)]
        (doseq [track (.getTracks stream)] (.stop track)))
      (when-let [ctx (:audio-ctx ms)]
        (.close ctx)))))

;; -- Register --

(provider/register! :gemini {:connect    connect
                              :send       send-event
                              :disconnect disconnect})
```

Note: This is a first working version. The `connect` function has a known issue — mic capture is initiated twice (once in `onopen` and once in `onmessage` for `setupComplete`). This will be cleaned up in Step 3.

- [ ] **Step 3: Fix the double mic-capture issue — restructure connect**

Replace the `connect` function with a cleaner version that sets up mic capture once, after `setupComplete`:

```clojure
(defn connect [{:keys [api-key model voice instructions tools]}]
  (let [ws-url (str "wss://generativelanguage.googleapis.com/ws/"
                    "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
                    "?key=" api-key)
        ws (js/WebSocket. ws-url)
        resumption-handle (atom nil)
        conn-atom (atom nil)]

    (set! (.-onopen ws)
          (fn [_]
            ;; Send setup message
            (.send ws (js/JSON.stringify
                       (clj->js
                        {:setup
                         {:model model
                          :generationConfig
                          {:responseModalities ["AUDIO"]
                           :speechConfig
                           {:voiceConfig
                            {:prebuiltVoiceConfig
                             {:voiceName (or voice "Aoede")}}}}
                          :systemInstruction
                          {:parts [{:text instructions}]}
                          :tools [(provider/tools->gemini-format tools)]
                          :contextWindowCompression
                          {:slidingWindow {}}
                          :sessionResumption {}}})))))

    (set! (.-onmessage ws)
          (fn [e]
            (let [msg (js->clj (js/JSON.parse (.-data e)) :keywordize-keys true)]
              (if (:setupComplete msg)
                ;; Setup complete — init audio and dispatch connected
                (let [playback-ctx (js/AudioContext. #js {:sampleRate 24000})
                      audio-state {:audio-ctx playback-ctx
                                   :next-play-time (atom 0)}]
                  (-> (setup-mic-capture
                       (fn [float32-data]
                         (when (= (.-readyState ws) 1)
                           (let [int16-data (float32->int16 float32-data)
                                 b64 (array-buffer->base64 (.-buffer int16-data))]
                             (.send ws (js/JSON.stringify
                                        (clj->js {:realtimeInput
                                                   {:mediaChunks
                                                    [{:mimeType "audio/pcm;rate=16000"
                                                      :data b64}]}}))))))
                       (fn [err]
                         (rf/dispatch [:session/error (str "Mic access failed: " err)])))
                      (.then (fn [mic]
                               (let [conn {:ws ws
                                           :audio-state audio-state
                                           :resumption-handle resumption-handle
                                           :mic mic}]
                                 (reset! conn-atom conn)
                                 (rf/dispatch [:session/connected :gemini conn]))))))

                ;; All other messages
                (when @conn-atom
                  (handle-server-message msg
                                         (:audio-state @conn-atom)
                                         resumption-handle))))))

    (set! (.-onerror ws)
          (fn [_]
            (rf/dispatch [:session/error "Gemini WebSocket error"])))

    (set! (.-onclose ws)
          (fn [_]
            (rf/dispatch [:session/error "Gemini session ended"])))))
```

Also update `disconnect` to use the new `:mic` key:

```clojure
(defn disconnect [conn]
  (when-let [ws (:ws conn)]
    (.close ws))
  (when-let [audio-state (:audio-state conn)]
    (when-let [ctx (:audio-ctx audio-state)]
      (.close ctx)))
  (when-let [mic (:mic conn)]
    (when-let [stream (:media-stream mic)]
      (doseq [track (.getTracks stream)] (.stop track)))
    (when-let [ctx (:audio-ctx mic)]
      (.close ctx))))
```

- [ ] **Step 4: Commit**

```bash
git add src/main/tutor/fx/gemini.cljs resources/public/js/pcm-processor.js
git commit -m "feat: add Gemini Live API provider with WebSocket + AudioWorklet

Implements connect/send/disconnect for Gemini using WebSocket transport,
AudioWorklet mic capture, Web Audio API playback, context window compression,
and session resumption."
```

---

### Task 4: Update Data Model (`db.cljs`)

Rename `api-key` → `openai-api-key`, add `google-api-key`.

**Files:**
- Modify: `src/main/tutor/db.cljs`

- [ ] **Step 1: Update `db.cljs`**

Replace the full file content:

```clojure
(ns tutor.db)

(def default-profile
  {:id nil
   :name ""
   :openai-api-key nil
   :google-api-key nil
   :voice nil
   :model nil
   :topic ""
   :speed "normal"
   :system-prompt ""
   :mcp-servers []           ; [{:url "..." :token nil}]
   :disabled-tools #{}       ; set of tool name strings to exclude
   :user-level nil
   :created-at nil})

(def default-db
  {:global {:openai-api-key nil
            :google-api-key nil
            :voice "verse"
            :model "gpt-realtime"
            :active-profile-id nil}
   :profiles {}
   :session {:status :disconnected
             :provider nil
             :conn nil
             :error nil}
   :conversation {:items []
                  :is-speaking false
                  :is-responding false}
   :board {:sections []}
   :vocab {:current-session []
           :by-profile {}}
   :ui {:show-settings false
        :show-vocab false
        :setup-step nil}})
```

- [ ] **Step 2: Commit**

```bash
git add src/main/tutor/db.cljs
git commit -m "refactor: rename api-key to openai-api-key, add google-api-key"
```

---

### Task 5: Update Events to Use Provider Protocol (`events.cljs`)

The big integration task — rewire all connection events to use the canonical protocol.

**Files:**
- Modify: `src/main/tutor/events.cljs`

- [ ] **Step 1: Update requires**

Replace:
```clojure
(:require [clojure.string :as str]
          [re-frame.core :as rf]
          [tutor.db :as db]
          [tutor.fx.storage]
          [tutor.fx.idb]
          [tutor.fx.rtc]
          [tutor.util.srs :as srs]
          [tutor.util.prompt :as prompt]
          [tutor.util.tools :as tools])
```

With:
```clojure
(:require [clojure.string :as str]
          [re-frame.core :as rf]
          [tutor.db :as db]
          [tutor.fx.storage]
          [tutor.fx.idb]
          [tutor.util.provider :as provider]
          [tutor.util.srs :as srs]
          [tutor.util.prompt :as prompt]
          [tutor.util.tools :as tools])
```

- [ ] **Step 2: Update `:connect` event to use provider protocol**

Replace the entire `:connect` event handler with:

```clojure
(rf/reg-event-fx
 :connect
 (fn [{:keys [db]} _]
   (let [profile (get-in db [:profiles (get-in db [:global :active-profile-id])])
         model (or (:model profile) (get-in db [:global :model]) "gpt-realtime")
         prov (provider/model->provider model)
         api-key (case prov
                   :openai (or (:openai-api-key profile) (get-in db [:global :openai-api-key]))
                   :gemini (or (:google-api-key profile) (get-in db [:global :google-api-key])))
         voice (or (:voice profile) (get-in db [:global :voice]))
         voice (if (some #{voice} (provider/voices-for-model model))
                 voice
                 (provider/default-voice-for-model model))
         due (srs/due-words (get-in db [:vocab :by-profile (:id profile)] []))
         summaries (get-in db [:summaries :by-profile (:id profile)] [])
         instructions (prompt/build-system-prompt profile due summaries)
         disabled (or (:disabled-tools profile) #{})
         enabled-tools (vec (remove #(disabled (:name %)) (tools/all-tool-definitions)))
         session-config {:model model
                         :modalities ["audio" "text"]
                         :voice voice
                         :input_audio_transcription {:model "whisper-1"}
                         :turn_detection {:type "semantic_vad"}
                         :instructions instructions
                         :tools enabled-tools
                         :tool_choice "auto"}
         session-config (if (seq (:mcp-servers profile))
                          (assoc session-config
                                 :mcp_servers
                                 (mapv (fn [{:keys [url token]}]
                                         (cond-> {:url url}
                                           token (assoc :client_secret token)))
                                       (:mcp-servers profile)))
                          session-config)]
     {:db (assoc db :session {:status :connecting :provider prov :conn nil :error nil})
      :session/connect {:provider prov
                        :api-key api-key
                        :model model
                        :voice voice
                        :instructions instructions
                        :tools enabled-tools
                        :session-config session-config}})))
```

- [ ] **Step 3: Update `:session/connected` (rename from `:rtc/connected`)**

Replace:
```clojure
(rf/reg-event-db
 :rtc/connected
 (fn [db [_ pc dc audio-el]]
   (-> db
       (assoc :session {:status :connected :pc pc :dc dc :audio-el audio-el :error nil})
       (assoc :conversation {:items [] :is-speaking false :is-responding false})
       (assoc-in [:board :sections] [])
       (assoc-in [:vocab :current-session] []))))
```

With:
```clojure
(rf/reg-event-db
 :session/connected
 (fn [db [_ provider conn]]
   (-> db
       (assoc :session {:status :connected :provider provider :conn conn :error nil})
       (assoc :conversation {:items [] :is-speaking false :is-responding false})
       (assoc-in [:board :sections] [])
       (assoc-in [:vocab :current-session] []))))
```

- [ ] **Step 4: Update `:session/error` (rename from `:rtc/error`)**

Replace:
```clojure
(rf/reg-event-db
 :rtc/error
 (fn [db [_ error-msg]]
   (-> db
       (assoc-in [:session :status] :error)
       (assoc-in [:session :error] error-msg))))
```

With:
```clojure
(rf/reg-event-db
 :session/error
 (fn [db [_ error-msg]]
   (-> db
       (assoc-in [:session :status] :error)
       (assoc-in [:session :error] error-msg))))
```

- [ ] **Step 5: Add canonical event handlers for speech/response**

Replace the `:rtc/server-event` dispatcher and `:session-ready` with individual canonical handlers:

Delete the entire `:rtc/server-event` block. Then add:

```clojure
(rf/reg-event-db
 :session/ready
 (fn [db _] db))

(rf/reg-event-db
 :speech-started
 (fn [db _]
   (assoc-in db [:conversation :is-speaking] true)))

(rf/reg-event-db
 :speech-stopped
 (fn [db _]
   (assoc-in db [:conversation :is-speaking] false)))

(rf/reg-event-db
 :response-started
 (fn [db _]
   (assoc-in db [:conversation :is-responding] true)))
```

Note: `:transcript-delta`, `:user-transcript`, and `:response-done` already exist as event handlers — they stay as-is.

- [ ] **Step 6: Update `:disconnect` to use provider protocol**

Replace:
```clojure
(rf/reg-event-fx
 :disconnect
 (fn [{:keys [db]} _]
   (let [items (get-in db [:conversation :items])
         has-conversation (> (count items) 1)]
     (cond-> {:db (assoc db :session {:status :disconnected :pc nil :dc nil :error nil})
              :rtc/disconnect {:pc (get-in db [:session :pc])
                               :dc (get-in db [:session :dc])
                               :audio-el (get-in db [:session :audio-el])}}
       has-conversation (assoc :dispatch [:summary/generate])))))
```

With:
```clojure
(rf/reg-event-fx
 :disconnect
 (fn [{:keys [db]} _]
   (let [items (get-in db [:conversation :items])
         has-conversation (> (count items) 1)
         provider (get-in db [:session :provider])
         conn (get-in db [:session :conn])]
     (cond-> {:db (assoc db :session {:status :disconnected :provider nil :conn nil :error nil})
              :session/disconnect {:provider provider :conn conn}}
       has-conversation (assoc :dispatch [:summary/generate])))))
```

- [ ] **Step 7: Update `send-tool-result` to use provider protocol**

Replace:
```clojure
(defn send-tool-result [db call-id output]
  {:rtc/send {:dc (get-in db [:session :dc])
              :event {:type "conversation.item.create"
                      :item {:type "function_call_output"
                             :call_id call-id
                             :output (js/JSON.stringify (clj->js output))}}}
   :dispatch-later [{:ms 50 :dispatch [:request-response]}]})
```

With:
```clojure
(defn send-tool-result [db call-id output]
  {:session/send {:provider (get-in db [:session :provider])
                  :conn (get-in db [:session :conn])
                  :event {:type :tool-result :call-id call-id :output output}}
   :dispatch-later [{:ms 50 :dispatch [:request-response]}]})
```

- [ ] **Step 8: Update `:request-response` to use provider protocol**

Replace:
```clojure
(rf/reg-event-fx
 :request-response
 (fn [{:keys [db]} _]
   {:rtc/send {:dc (get-in db [:session :dc])
               :event {:type "response.create"}}}))
```

With:
```clojure
(rf/reg-event-fx
 :request-response
 (fn [{:keys [db]} _]
   {:session/send {:provider (get-in db [:session :provider])
                   :conn (get-in db [:session :conn])
                   :event {:type :response-create}}}))
```

- [ ] **Step 9: Update `:global/update-api-key` and `:setup/save-api-key`**

Replace:
```clojure
(rf/reg-event-fx
 :global/update-api-key
 (fn [{:keys [db]} [_ key]]
   {:db (assoc-in db [:global :api-key] key)
    :dispatch [:persist!]}))
```

With:
```clojure
(rf/reg-event-fx
 :global/update-api-key
 (fn [{:keys [db]} [_ provider key]]
   {:db (assoc-in db [:global (case provider
                                :openai :openai-api-key
                                :google :google-api-key)] key)
    :dispatch [:persist!]}))
```

Replace:
```clojure
(rf/reg-event-fx
 :setup/save-api-key
 (fn [{:keys [db]} [_ api-key]]
   {:db (assoc-in db [:global :api-key] api-key)
    :dispatch [:persist!]}))
```

With:
```clojure
(rf/reg-event-fx
 :setup/save-api-key
 (fn [{:keys [db]} [_ provider api-key]]
   {:db (assoc-in db [:global (case provider
                                :openai :openai-api-key
                                :google :google-api-key)] api-key)
    :dispatch [:persist!]}))
```

- [ ] **Step 10: Update `:summary/generate` to use renamed key**

Replace `(get-in db [:profiles profile-id :api-key])` with `(get-in db [:profiles profile-id :openai-api-key])` and `(get-in db [:global :api-key])` with `(get-in db [:global :openai-api-key])`:

```clojure
(rf/reg-event-fx
 :summary/generate
 (fn [{:keys [db]} _]
   (let [items (get-in db [:conversation :items])
         profile-id (get-in db [:global :active-profile-id])
         api-key (or (get-in db [:profiles profile-id :openai-api-key])
                     (get-in db [:global :openai-api-key]))]
     (when (and (seq items) api-key)
       {:summary/call-api {:api-key api-key
                           :transcript (transcript->text items)
                           :on-success [:summary/store profile-id]}}))))
```

Note: Summary generation still uses the OpenAI chat API (`gpt-4o-mini`). This is fine — it's a separate concern from the realtime provider.

- [ ] **Step 11: Commit**

```bash
git add src/main/tutor/events.cljs
git commit -m "refactor: rewire events to use provider protocol

All connection logic now flows through :session/connect, :session/send,
:session/disconnect. Provider-specific wire formats are handled internally
by each provider module."
```

---

### Task 6: Update Subscriptions (`subs.cljs`)

**Files:**
- Modify: `src/main/tutor/subs.cljs`

- [ ] **Step 1: Update key references**

Replace `(get-in db [:global :api-key])` with a check for either key, and update `:app-state` to check for either provider's key:

```clojure
(ns tutor.subs
  (:require [re-frame.core :as rf]))

;; -- Global --
(rf/reg-sub :global (fn [db _] (:global db)))
(rf/reg-sub :openai-api-key (fn [db _] (get-in db [:global :openai-api-key])))
(rf/reg-sub :google-api-key (fn [db _] (get-in db [:global :google-api-key])))
(rf/reg-sub :active-profile-id (fn [db _] (get-in db [:global :active-profile-id])))

;; -- Profiles --
(rf/reg-sub :profiles (fn [db _] (:profiles db)))

(rf/reg-sub
 :active-profile
 :<- [:active-profile-id]
 :<- [:profiles]
 (fn [[id profiles] _]
   (get profiles id)))

(rf/reg-sub
 :has-any-api-key
 :<- [:openai-api-key]
 :<- [:google-api-key]
 (fn [[openai google] _]
   (or (seq openai) (seq google))))

;; -- Session --
(rf/reg-sub :session (fn [db _] (:session db)))
(rf/reg-sub :session-status (fn [db _] (get-in db [:session :status])))

;; -- Conversation --
(rf/reg-sub :conversation (fn [db _] (:conversation db)))
(rf/reg-sub :is-speaking (fn [db _] (get-in db [:conversation :is-speaking])))
(rf/reg-sub :is-responding (fn [db _] (get-in db [:conversation :is-responding])))
(rf/reg-sub :conversation-items (fn [db _] (get-in db [:conversation :items])))

;; -- Board --
(rf/reg-sub :board-sections (fn [db _] (get-in db [:board :sections])))

;; -- Vocab --
(rf/reg-sub :vocab-current-session (fn [db _] (get-in db [:vocab :current-session])))

(rf/reg-sub
 :vocab-for-profile
 (fn [db _]
   (let [profile-id (get-in db [:global :active-profile-id])]
     (get-in db [:vocab :by-profile profile-id] []))))

;; -- UI --
(rf/reg-sub :ui (fn [db _] (:ui db)))
(rf/reg-sub :show-settings (fn [db _] (get-in db [:ui :show-settings])))
(rf/reg-sub :show-vocab (fn [db _] (get-in db [:ui :show-vocab])))
(rf/reg-sub :setup-step (fn [db _] (get-in db [:ui :setup-step])))

(rf/reg-sub
 :app-state
 :<- [:has-any-api-key]
 :<- [:active-profile-id]
 (fn [[has-key profile-id] _]
   (cond
     (not has-key) :needs-setup
     (nil? profile-id) :needs-setup
     :else :ready)))
```

- [ ] **Step 2: Commit**

```bash
git add src/main/tutor/subs.cljs
git commit -m "refactor: update subs for dual API key model"
```

---

### Task 7: Update Settings UI (`settings.cljs`)

Two API key fields, provider-grouped model dropdown, filtered voice dropdown.

**Files:**
- Modify: `src/main/tutor/views/settings.cljs`

- [ ] **Step 1: Update requires and top-level defs**

Replace the entire top section (through `speed-options`) with:

```clojure
(ns tutor.views.settings
  (:require [reagent.core :as r]
            [re-frame.core :as rf]
            [tutor.util.tools :as tools]
            [tutor.util.provider :as provider]))

(def speed-options
  [["slow" "Slow — clear and deliberate"]
   ["normal" "Normal — conversational pace"]
   ["fast" "Fast — natural native speed"]])
```

Remove the old `voice-options` and `model-options` defs — they now live in `provider.cljs`.

- [ ] **Step 2: Update `profile-editor` — model dropdown, voice dropdown, API keys**

Replace the entire `profile-editor` function:

```clojure
(defn profile-editor [profile-id]
  (let [profile @(rf/subscribe [:profiles])
        p (get profile profile-id)
        effective-model (or (:model p) (get @(rf/subscribe [:global]) :model) "gpt-realtime")]
    (when p
      [:div.profile-editor
       [:h3 (:name p)]
       [:div.field
        [:label.label "Profile Name"]
        [:input {:value (:name p)
                 :on-change #(rf/dispatch [:profile/update profile-id :name (.. % -target -value)])}]]
       [:div.field
        [:label.label "Topic"]
        [:input {:value (:topic p)
                 :on-change #(rf/dispatch [:profile/update profile-id :topic (.. % -target -value)])}]]
       [:div.field
        [:label.label "Speed"]
        [:select {:value (or (:speed p) "normal")
                  :on-change #(rf/dispatch [:profile/update profile-id :speed (.. % -target -value)])}
         (for [[val label] speed-options]
           ^{:key val} [:option {:value val} label])]]
       [:div.field
        [:label.label "Voice Override (optional)"]
        [:select {:value (or (:voice p) "")
                  :on-change #(let [v (.. % -target -value)]
                                (rf/dispatch [:profile/update profile-id :voice
                                              (when (seq v) v)]))}
         [:option {:value ""} "Use global default"]
         (for [v (provider/voices-for-model effective-model)]
           ^{:key v} [:option {:value v} v])]]
       [:div.field
        [:label.label "Model Override (optional)"]
        [:select {:value (or (:model p) "")
                  :on-change #(let [v (.. % -target -value)]
                                (rf/dispatch [:profile/update profile-id :model
                                              (when (seq v) v)]))}
         [:option {:value ""} "Use global default"]
         [:optgroup {:label "OpenAI"}
          (for [[val label _] (filter #(= :openai (nth % 2)) provider/model-options)]
            ^{:key val} [:option {:value val} label])]
         [:optgroup {:label "Google Gemini"}
          (for [[val label _] (filter #(= :gemini (nth % 2)) provider/model-options)]
            ^{:key val} [:option {:value val} label])]]]
       [:div.field
        [:label.label "Custom Instructions"]
        [:textarea {:value (:system-prompt p)
                    :on-change #(rf/dispatch [:profile/update profile-id :system-prompt (.. % -target -value)])}]]
       [:div.field
        [:label.label "OpenAI API Key Override (optional)"]
        [:input {:type "password"
                 :placeholder "Uses global key if empty"
                 :value (or (:openai-api-key p) "")
                 :on-change #(let [v (.. % -target -value)]
                               (rf/dispatch [:profile/update profile-id :openai-api-key
                                             (when (seq v) v)]))}]]
       [:div.field
        [:label.label "Google API Key Override (optional)"]
        [:input {:type "password"
                 :placeholder "Uses global key if empty"
                 :value (or (:google-api-key p) "")
                 :on-change #(let [v (.. % -target -value)]
                               (rf/dispatch [:profile/update profile-id :google-api-key
                                             (when (seq v) v)]))}]]
       [tool-toggles profile-id (or (:disabled-tools p) #{})]
       [mcp-server-list
        (:mcp-servers p)
        #(rf/dispatch [:profile/update profile-id :mcp-servers %])]
       (when (:user-level p)
         [:div.field
          [:label.label "Assessed Level"]
          [:span (:user-level p)]])])))
```

- [ ] **Step 3: Update `settings-modal` — global API key fields, model/voice dropdowns**

Replace the modal body section inside `settings-modal`. Find the `[:div.modal-body` block and replace its contents:

```clojure
[:div.modal-body
 [:div.field
  [:label.label "OpenAI API Key"]
  [:input {:type "password"
           :value (:openai-api-key global)
           :on-change #(rf/dispatch [:global/update :openai-api-key (.. % -target -value)])}]]
 [:div.field
  [:label.label "Google API Key"]
  [:input {:type "password"
           :value (:google-api-key global)
           :on-change #(rf/dispatch [:global/update :google-api-key (.. % -target -value)])}]]
 (let [effective-model (or (:model global) "gpt-realtime")]
   [:<>
    [:div.field
     [:label.label "Default Voice"]
     [:select {:value (or (:voice global) (provider/default-voice-for-model effective-model))
               :on-change #(rf/dispatch [:global/update :voice (.. % -target -value)])}
      (for [v (provider/voices-for-model effective-model)]
        ^{:key v} [:option {:value v} v])]]
    [:div.field
     [:label.label "Default Model"]
     [:select {:value effective-model
               :on-change #(rf/dispatch [:global/update :model (.. % -target -value)])}
      [:optgroup {:label "OpenAI"}
       (for [[val label _] (filter #(= :openai (nth % 2)) provider/model-options)]
         ^{:key val} [:option {:value val} label])]
      [:optgroup {:label "Google Gemini"}
       (for [[val label _] (filter #(= :gemini (nth % 2)) provider/model-options)]
         ^{:key val} [:option {:value val} label])]]]])
 [:hr]
 ;; ... rest of profiles section stays the same
```

- [ ] **Step 4: Commit**

```bash
git add src/main/tutor/views/settings.cljs
git commit -m "feat: update settings UI for dual provider support

Model dropdown grouped by provider, voice dropdown filtered by
selected model's provider, separate API key fields for OpenAI and Google."
```

---

### Task 8: Update Setup Wizard (`views/setup.cljs`)

Accept either provider's API key during onboarding.

**Files:**
- Modify: `src/main/tutor/views/setup.cljs`

- [ ] **Step 1: Replace the setup wizard**

```clojure
(ns tutor.views.setup
  (:require [reagent.core :as r]
            [re-frame.core :as rf]))

(defn api-key-step [on-next]
  (let [openai-key (r/atom "")
        google-key (r/atom "")]
    (fn []
      [:div.setup-step
       [:h2 "Welcome to Tutor"]
       [:p.setup-desc "Enter at least one API key to get started. "
        "Your keys are stored locally in this browser."]
       [:div.field
        [:label.label "OpenAI API Key"]
        [:input {:type "password"
                 :placeholder "sk-..."
                 :value @openai-key
                 :on-change #(reset! openai-key (.. % -target -value))}]]
       [:div.field
        [:label.label "Google API Key"]
        [:input {:type "password"
                 :placeholder "AIza..."
                 :value @google-key
                 :on-change #(reset! google-key (.. % -target -value))}]]
       [:button.primary {:on-click #(do
                                      (when (seq @openai-key)
                                        (rf/dispatch [:setup/save-api-key :openai @openai-key]))
                                      (when (seq @google-key)
                                        (rf/dispatch [:setup/save-api-key :google @google-key]))
                                      (on-next))
                         :disabled (and (empty? @openai-key) (empty? @google-key))}
        "Continue"]])))

(defn profile-step []
  (let [form (r/atom {:name "" :topic "" :custom-prompt ""})]
    (fn []
      [:div.setup-step
       [:h2 "Create Your First Profile"]
       [:p.setup-desc "Each profile is a learning context — a topic, language, skill, or anything you want to learn."]
       [:div.field
        [:label.label "What do you want to learn?"]
        [:input {:type "text"
                 :placeholder "e.g., Japanese, guitar theory, organic chemistry..."
                 :value (:topic @form)
                 :on-change #(swap! form assoc :topic (.. % -target -value))}]]
       [:div.field
        [:label.label "Profile name"]
        [:input {:type "text"
                 :placeholder "e.g., Japanese Conversation, Music Theory"
                 :value (:name @form)
                 :on-change #(swap! form assoc :name (.. % -target -value))}]]
       [:div.field
        [:label.label "Any specific focus? (optional)"]
        [:textarea {:placeholder "e.g., Business vocabulary, jazz harmony, reaction mechanisms..."
                    :value (:custom-prompt @form)
                    :on-change #(swap! form assoc :custom-prompt (.. % -target -value))}]]
       [:button.primary {:on-click #(when (and (seq (:name @form)) (seq (:topic @form)))
                                      (rf/dispatch [:setup/create-profile @form]))
                         :disabled (or (empty? (:name @form)) (empty? (:topic @form)))}
        "Start Learning"]])))

(defn setup-wizard []
  (let [step (r/atom :api-key)]
    (fn []
      [:div.setup-container
       (case @step
         :api-key [api-key-step #(reset! step :profile)]
         :profile [profile-step])])))
```

- [ ] **Step 2: Commit**

```bash
git add src/main/tutor/views/setup.cljs
git commit -m "feat: setup wizard accepts either OpenAI or Google API key"
```

---

### Task 9: Update Core Entry Point (`core.cljs`)

Require new provider modules so they self-register.

**Files:**
- Modify: `src/main/tutor/core.cljs`

- [ ] **Step 1: Update requires**

```clojure
(ns tutor.core
  (:require [reagent.dom :as rdom]
            [re-frame.core :as rf]
            [tutor.events]
            [tutor.subs]
            [tutor.fx.storage]
            [tutor.fx.idb]
            [tutor.util.provider]
            [tutor.fx.openai]
            [tutor.fx.gemini]
            [tutor.views.app :as app]))

(defn mount-root []
  (rf/clear-subscription-cache!)
  (rdom/render [app/root]
               (.getElementById js/document "app")))

(defn init []
  (rf/dispatch-sync [:initialize])
  (mount-root))
```

- [ ] **Step 2: Commit**

```bash
git add src/main/tutor/core.cljs
git commit -m "refactor: require provider modules for self-registration"
```

---

### Task 10: Fix Existing Tests

Tests reference tool count and may reference old APIs.

**Files:**
- Modify: `src/test/tutor/tools_test.cljs`
- Modify: `src/test/tutor/util/prompt_test.cljs`

- [ ] **Step 1: Update tool count test**

In `tools_test.cljs`, the tool count is currently 6 but `all-tool-definitions` returns 7 tools (board_write, board_section, board_clear, board_chart, record_vocabulary, mark_reviewed, set_user_level). Check current count:

```clojure
;; In tools_test.cljs, update if needed:
(deftest test-tool-count
  (testing "Has all 7 built-in tools"
    (is (= 7 (count (tools/all-tool-definitions))))))
```

- [ ] **Step 2: Update prompt tests — `build-system-prompt` now takes 3 args**

The prompt tests already pass 2 args `(prompt/build-system-prompt profile due)` but the function signature is `[profile due-words summaries]`. Check if tests already pass 3 args or need updating. Looking at the test file, some calls pass 2 args — add `[]` as third arg if missing:

In `prompt_test.cljs`, ensure all calls have 3 args:
- `(prompt/build-system-prompt profile [])` → `(prompt/build-system-prompt profile [] [])`
- `(prompt/build-system-prompt profile due)` → `(prompt/build-system-prompt profile due [])`

- [ ] **Step 3: Run all tests**

Run: `npx shadow-cljs compile test && node target/test/test.js`
Expected: All tests PASS

- [ ] **Step 4: Commit**

```bash
git add src/test/tutor/tools_test.cljs src/test/tutor/util/prompt_test.cljs
git commit -m "fix: update tests for provider integration changes"
```

---

### Task 11: Compile and Smoke Test

Verify the full app compiles and the existing OpenAI path still works.

**Files:** None (verification only)

- [ ] **Step 1: Compile the app**

Run: `npx shadow-cljs compile app`
Expected: Build succeeds with no errors

- [ ] **Step 2: Run all tests**

Run: `npx shadow-cljs compile test && node target/test/test.js`
Expected: All tests PASS

- [ ] **Step 3: Manual smoke test**

Start dev server: `npx shadow-cljs watch app`

1. Open `http://localhost:8080`
2. Enter an OpenAI API key in the setup wizard
3. Create a profile
4. Verify model dropdown in Settings shows both OpenAI and Gemini groups
5. Select an OpenAI model, start a conversation — verify audio works as before
6. If you have a Google API key: select a Gemini model, start a conversation — verify WebSocket connects and audio flows

- [ ] **Step 4: Final commit (if any fixes needed)**

```bash
git add -A
git commit -m "fix: address compilation/smoke test issues"
```
