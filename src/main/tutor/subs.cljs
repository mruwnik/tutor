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
