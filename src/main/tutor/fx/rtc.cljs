(ns tutor.fx.rtc
  (:require [re-frame.core :as rf]))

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

(rf/reg-fx
 :rtc/connect
 (fn [{:keys [api-key session-config]}]
   (-> (fetch-ephemeral-token api-key (:model session-config) (:voice session-config))
       (.then (fn [token]
                (setup-peer-connection
                 token
                 session-config
                 (fn [event] (rf/dispatch [:rtc/server-event event]))
                 (fn [pc dc audio-el] (rf/dispatch [:rtc/connected pc dc audio-el]))
                 (fn [err] (rf/dispatch [:rtc/error (str err)])))))
       (.catch (fn [err] (rf/dispatch [:rtc/error (str err)]))))))

(rf/reg-fx
 :rtc/send
 (fn [{:keys [dc event]}]
   (when dc
     (.send dc (js/JSON.stringify (clj->js event))))))

(rf/reg-fx
 :rtc/disconnect
 (fn [{:keys [pc dc audio-el]}]
   (when dc (.close dc))
   (when audio-el
     (when-let [src (.-srcObject audio-el)]
       (doseq [track (.getTracks src)] (.stop track)))
     (.remove audio-el))
   (when pc (.close pc))))
