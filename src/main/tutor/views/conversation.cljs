(ns tutor.views.conversation
  (:require [re-frame.core :as rf]
            [clojure.string :as str]))

(defn pulse-indicator []
  (let [status @(rf/subscribe [:session-status])
        speaking @(rf/subscribe [:is-speaking])
        responding @(rf/subscribe [:is-responding])]
    (let [css-class (cond
                      speaking "pulse speaking"
                      responding "pulse responding"
                      (= :connected status) "pulse idle"
                      :else "pulse off")
          label (cond
                  speaking "You're speaking..."
                  responding "Speaking..."
                  (= :connected status) "Listening..."
                  (= :connecting status) "Connecting..."
                  :else "")]
      [:div.voice-state
       [:div {:class css-class}]
       [:span.voice-label label]])))

(defn- split-into-lines [text]
  (when (seq text)
    (->> (str/split text #"(?<=[.!?。！？])\s+")
         (remove str/blank?))))

(defn transcript-display []
  (let [items @(rf/subscribe [:conversation-items])]
    [:div.transcript
     (for [item (take-last 4 items)]
       ^{:key (:id item)}
       [:div {:class (str "transcript-item " (name (:role item)))}
        (for [[idx line] (map-indexed vector (split-into-lines (:transcript item)))]
          ^{:key idx}
          [:p.transcript-line line])])]))

(defn conversation-panel []
  [:div.conversation-panel
   [pulse-indicator]
   [transcript-display]])
