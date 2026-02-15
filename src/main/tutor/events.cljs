(ns tutor.events
  (:require [re-frame.core :as rf]
            [tutor.db :as db]
            [tutor.fx.storage]
            [tutor.fx.idb]
            [tutor.util.srs :as srs]))

;; -- Initialize --

(rf/reg-event-fx
 :initialize
 [(rf/inject-cofx :storage/load)]
 (fn [{:keys [stored-state]} _]
   (let [db (if stored-state
              (-> db/default-db
                  (assoc :global (or (:global stored-state) (:global db/default-db)))
                  (assoc :profiles (or (:profiles stored-state) {})))
              db/default-db)]
     {:db db})))

;; -- Persistence --

(rf/reg-event-fx
 :persist!
 (fn [{:keys [db]} _]
   {:storage/save {:global (:global db)
                   :profiles (:profiles db)}}))

;; -- UI --

(rf/reg-event-db
 :set-ui
 (fn [db [_ key value]]
   (assoc-in db [:ui key] value)))

;; -- Vocab --

(rf/reg-event-fx
 :vocab/load-for-profile
 (fn [_ [_ profile-id]]
   {:idb/load-profile-vocab {:profile-id profile-id
                             :on-success [:vocab/loaded profile-id]}}))

(rf/reg-event-db
 :vocab/loaded
 (fn [db [_ profile-id words]]
   (assoc-in db [:vocab :by-profile profile-id] words)))

(rf/reg-event-fx
 :vocab/save-word
 (fn [{:keys [db]} [_ word-data]]
   (let [profile-id (get-in db [:global :active-profile-id])
         item (srs/make-vocab-item (assoc word-data :profile-id profile-id))]
     {:db (-> db
              (update-in [:vocab :current-session] conj item)
              (update-in [:vocab :by-profile profile-id] conj item))
      :idb/put {:item item}})))

;; -- Setup --

(rf/reg-event-fx
 :setup/save-api-key
 (fn [{:keys [db]} [_ api-key]]
   {:db (assoc-in db [:global :api-key] api-key)
    :dispatch [:persist!]}))

(rf/reg-event-fx
 :setup/create-profile
 (fn [{:keys [db]} [_ {:keys [name language custom-prompt]}]]
   (let [id (str (random-uuid))
         profile {:id id
                  :name name
                  :api-key nil
                  :voice "marin"
                  :language language
                  :system-prompt (or custom-prompt "")
                  :mcp-servers []
                  :user-level nil
                  :created-at (.toISOString (js/Date.))}]
     {:db (-> db
              (assoc-in [:profiles id] profile)
              (assoc-in [:global :active-profile-id] id))
      :dispatch [:persist!]})))
