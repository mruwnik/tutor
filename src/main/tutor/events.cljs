(ns tutor.events
  (:require [re-frame.core :as rf]
            [tutor.db :as db]))

(rf/reg-event-db
 :initialize
 (fn [_ _]
   db/default-db))

(rf/reg-event-db
 :set-ui
 (fn [db [_ key value]]
   (assoc-in db [:ui key] value)))
