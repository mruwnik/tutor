(ns tutor.views.profile-selector
  (:require [re-frame.core :as rf]))

(defn profile-selector []
  (let [profiles @(rf/subscribe [:profiles])
        active-id @(rf/subscribe [:active-profile-id])]
    [:select.profile-select
     {:value (or active-id "")
      :on-change #(rf/dispatch [:profile/switch (.. % -target -value)])}
     (for [[id p] profiles]
       ^{:key id}
       [:option {:value id} (:name p)])]))
