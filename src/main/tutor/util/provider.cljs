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
