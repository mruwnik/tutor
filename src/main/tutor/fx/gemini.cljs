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
        len (.-length bytes)
        ;; Process in chunks of 8192 to avoid call stack limits on String.fromCharCode
        chunk-size 8192]
    (loop [i 0 parts #js []]
      (if (< i len)
        (let [end (min (+ i chunk-size) len)
              slice (.subarray bytes i end)]
          (.push parts (.apply js/String.fromCharCode nil slice))
          (recur end parts))
        (js/btoa (.join parts ""))))))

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
  [{:keys [audio-ctx next-play-time active-sources]} pcm-data sample-rate]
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
      (set! (.-onended source) (fn [] (swap! active-sources disj source)))
      (swap! active-sources conj source)
      (reset! next-play-time (+ play-at (.-duration buffer))))))

(defn- cancel-playback
  "Stop all queued audio sources immediately."
  [{:keys [next-play-time active-sources]}]
  (doseq [source @active-sources]
    (try (.stop source) (catch js/Error _)))
  (reset! active-sources #{})
  (reset! next-play-time 0))

;; -- Gemini server event normalization --

(defn- normalize-server-content
  "Extract text deltas and audio from serverContent messages."
  [msg audio-state]
  (let [parts (get-in msg [:serverContent :modelTurn :parts])
        turn-complete (get-in msg [:serverContent :turnComplete])
        interrupted (get-in msg [:serverContent :interrupted])]
    ;; Cancel queued audio on interruption
    (when interrupted
      (cancel-playback audio-state))
    (doseq [part parts]
      (when-let [text (:text part)]
        (rf/dispatch [:transcript-delta {:delta text}]))
      (when-let [inline-data (:inlineData part)]
        (let [pcm-data (base64->array-buffer (:data inline-data))]
          (play-audio-chunk audio-state pcm-data 24000))))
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
    nil ;; handled separately in onmessage

    (:serverContent msg)
    (normalize-server-content msg audio-state)

    (:toolCall msg)
    (normalize-tool-call msg)

    (:toolCallCancellation msg)
    nil

    (:sessionResumptionUpdate msg)
    (let [update (:sessionResumptionUpdate msg)]
      (when (and (:resumable update) (:newHandle update))
        (reset! resumption-handle (:newHandle update))))))

;; -- Mic capture setup --

(defn- setup-mic-capture
  "Set up AudioWorklet mic capture. Returns promise of {:audio-ctx :media-stream :worklet-node}."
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
        conn-atom (atom nil)]

    (set! (.-onopen ws)
          (fn [_]
            (js/console.log "Gemini WS opened, sending setup for model:" model)
            (.send ws (js/JSON.stringify
                       (clj->js
                        {:setup
                         {:model (str "models/" model)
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

    (letfn [(handle-parsed [msg]
              (if (:setupComplete msg)
                (let [playback-ctx (js/AudioContext. #js {:sampleRate 24000})
                      audio-state {:audio-ctx playback-ctx
                                   :next-play-time (atom 0)
                                   :active-sources (atom #{})}]
                  (-> (setup-mic-capture
                       (fn [float32-data]
                         (when (= (.-readyState ws) 1)
                           (let [int16-data (float32->int16 float32-data)
                                 b64 (array-buffer->base64 (.-buffer int16-data))]
                             (.send ws (js/JSON.stringify
                                        (clj->js {:realtimeInput
                                                  {:audio {:mimeType "audio/pcm;rate=16000"
                                                           :data b64}}}))))))
                       (fn [err]
                         (rf/dispatch [:session/error (str "Mic access failed: " err)])))
                      (.then (fn [mic]
                               (let [conn {:ws ws
                                           :audio-state audio-state
                                           :resumption-handle resumption-handle
                                           :mic mic}]
                                 (reset! conn-atom conn)
                                 (rf/dispatch [:session/connected :gemini conn]))))))
                (when @conn-atom
                  (handle-server-message msg
                                         (:audio-state @conn-atom)
                                         resumption-handle))))]

      ;; Use arraybuffer for synchronous decoding (lower latency than Blob)
      (set! (.-binaryType ws) "arraybuffer")

      (set! (.-onmessage ws)
            (fn [e]
              (let [data (.-data e)
                    text (if (string? data)
                           data
                           ;; ArrayBuffer — decode synchronously
                           (.decode (js/TextDecoder.) data))]
                (when-let [msg (try (js->clj (js/JSON.parse text) :keywordize-keys true)
                                    (catch js/Error err
                                      (js/console.warn "Gemini WS parse error:" err)
                                      nil))]
                  (handle-parsed msg))))))

    (set! (.-onerror ws)
          (fn [e]
            (js/console.error "Gemini WS error:" e)
            (rf/dispatch [:session/error "Gemini WebSocket error"])))

    (set! (.-onclose ws)
          (fn [e]
            (let [code (.-code e)
                  reason (.-reason e)]
              (js/console.warn "Gemini WS closed:" code reason)
              ;; Don't dispatch error if we closed it intentionally (code 1000)
              (when (not= code 1000)
                (rf/dispatch [:session/error
                              (str "Gemini session ended (code " code
                                   (when (seq reason) (str ": " reason))
                                   ")")])))))))

(defn send-event [conn event]
  (when-let [ws (:ws conn)]
    (when (= (.-readyState ws) 1)
      (let [wire (case (:type event)
                   :tool-result
                   {:toolResponse
                    {:functionResponses
                     [{:id (:call-id event)
                       :response (:output event)}]}}
                   :response-create nil
                   nil)]
        (when wire
          (.send ws (js/JSON.stringify (clj->js wire))))))))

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

;; -- Register --

(provider/register! :gemini {:connect    connect
                             :send       send-event
                             :disconnect disconnect})
