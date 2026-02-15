(ns tutor.core
  (:require [reagent.dom :as rdom]
            [re-frame.core :as rf]))

(rf/reg-event-db :initialize (fn [_ _] {}))
(rf/reg-sub :app-state (fn [db _] :ready))

(defn root []
  [:div "Language Tutor"])

(defn mount-root []
  (rf/clear-subscription-cache!)
  (rdom/render [root]
               (.getElementById js/document "app")))

(defn init []
  (rf/dispatch-sync [:initialize])
  (mount-root))
