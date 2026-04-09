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
    (set! (.-ontrack pc)
          (fn [e] (set! (.-srcObject audio-el) (aget (.-streams e) 0))))
    (-> (js/navigator.mediaDevices.getUserMedia #js {:audio true})
        (.then (fn [ms]
                 (.addTrack pc (.at (.getTracks ms) 0) ms)
                 (let [dc (.createDataChannel pc "oai-events")]
                   (set! (.-onopen dc)
                         (fn [_]
                           (.send dc (js/JSON.stringify
                                      (clj->js {:type "session.update"
                                                :session session-config})))
                           (on-connected pc dc audio-el)))
                   (set! (.-onmessage dc)
                         (fn [e]
                           (let [event (js->clj (js/JSON.parse (.-data e))
                                                :keywordize-keys true)]
                             (on-event event)))))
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
