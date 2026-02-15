(ns tutor.fx.storage
  (:require [re-frame.core :as rf]))

(def storage-key "tutor-state")

(defn save! [data]
  (.setItem js/localStorage storage-key (js/JSON.stringify (clj->js data))))

(defn load! []
  (when-let [raw (.getItem js/localStorage storage-key)]
    (js->clj (js/JSON.parse raw) :keywordize-keys true)))

(rf/reg-fx
 :storage/save
 (fn [data]
   (save! data)))

(rf/reg-cofx
 :storage/load
 (fn [coeffects _]
   (assoc coeffects :stored-state (load!))))
