(ns tutor.views.settings
  (:require [reagent.core :as r]
            [re-frame.core :as rf]))

(def voice-options
  ["alloy" "ash" "ballad" "coral" "echo" "sage" "shimmer" "verse" "marin" "cedar"])

(def speed-options
  [["slow" "Slow — clear and deliberate"]
   ["normal" "Normal — conversational pace"]
   ["fast" "Fast — natural native speed"]])

(defn mcp-server-list [servers on-change]
  (let [new-url (r/atom "")]
    (fn [servers on-change]
      [:div.mcp-servers
       [:label.label "MCP Server URLs"]
       (for [[idx url] (map-indexed vector servers)]
         ^{:key idx}
         [:div.mcp-row
          [:span.mcp-url url]
          [:button.secondary.small
           {:on-click #(on-change (vec (concat (subvec servers 0 idx)
                                               (subvec servers (inc idx)))))}
           "x"]])
       [:div.mcp-add
        [:input {:type "text"
                 :placeholder "https://your-mcp-server.example.com"
                 :value @new-url
                 :on-change #(reset! new-url (.. % -target -value))}]
        [:button.secondary {:on-click #(when (seq @new-url)
                                         (on-change (conj servers @new-url))
                                         (reset! new-url ""))}
         "Add"]]])))

(defn profile-editor [profile-id]
  (let [profile @(rf/subscribe [:profiles])
        p (get profile profile-id)]
    (when p
      [:div.profile-editor
       [:h3 (:name p)]
       [:div.field
        [:label.label "Profile Name"]
        [:input {:value (:name p)
                 :on-change #(rf/dispatch [:profile/update profile-id :name (.. % -target -value)])}]]
       [:div.field
        [:label.label "Topic"]
        [:input {:value (:topic p)
                 :on-change #(rf/dispatch [:profile/update profile-id :topic (.. % -target -value)])}]]
       [:div.field
        [:label.label "Speed"]
        [:select {:value (or (:speed p) "normal")
                  :on-change #(rf/dispatch [:profile/update profile-id :speed (.. % -target -value)])}
         (for [[val label] speed-options]
           ^{:key val} [:option {:value val} label])]]
       [:div.field
        [:label.label "Voice"]
        [:select {:value (:voice p)
                  :on-change #(rf/dispatch [:profile/update profile-id :voice (.. % -target -value)])}
         (for [v voice-options]
           ^{:key v} [:option {:value v} v])]]
       [:div.field
        [:label.label "Custom Instructions"]
        [:textarea {:value (:system-prompt p)
                    :on-change #(rf/dispatch [:profile/update profile-id :system-prompt (.. % -target -value)])}]]
       [:div.field
        [:label.label "API Key Override (optional)"]
        [:input {:type "password"
                 :placeholder "Uses global key if empty"
                 :value (or (:api-key p) "")
                 :on-change #(let [v (.. % -target -value)]
                               (rf/dispatch [:profile/update profile-id :api-key
                                             (when (seq v) v)]))}]]
       [mcp-server-list
        (:mcp-servers p)
        #(rf/dispatch [:profile/update profile-id :mcp-servers %])]
       (when (:user-level p)
         [:div.field
          [:label.label "Assessed Level"]
          [:span (:user-level p)]])])))

(defn settings-modal []
  (let [editing (r/atom nil)]
    (fn []
      (let [show @(rf/subscribe [:show-settings])
            profiles @(rf/subscribe [:profiles])
            active-id @(rf/subscribe [:active-profile-id])
            global @(rf/subscribe [:global])]
        (when (and (nil? @editing) active-id)
          (reset! editing active-id))
        (when show
          [:div.modal-overlay {:on-click #(rf/dispatch [:set-ui :show-settings false])}
           [:div.modal {:on-click #(.stopPropagation %)}
            [:div.modal-header
             [:h2 "Settings"]
             [:button.secondary {:on-click #(rf/dispatch [:set-ui :show-settings false])} "Close"]]
            [:div.modal-body
             [:div.field
              [:label.label "Global API Key"]
              [:input {:type "password"
                       :value (:api-key global)
                       :on-change #(rf/dispatch [:global/update-api-key (.. % -target -value)])}]]
             [:hr]
             [:h3 "Profiles"]
             [:div.profile-tabs
              (for [[id p] profiles]
                ^{:key id}
                [:button {:class (str "secondary " (when (= id @editing) "active"))
                          :on-click #(reset! editing id)}
                 (:name p)])
              [:button.secondary
               {:on-click #(rf/dispatch [:setup/create-profile
                                         {:name "New Profile" :topic ""}])}
               "+"]]
             (when @editing
               [profile-editor @editing])
             [:div.profile-actions
              [:button.secondary
               {:on-click #(when (not= @editing active-id)
                             (rf/dispatch [:profile/switch @editing]))}
               "Switch to This Profile"]
              [:button.secondary.danger
               {:on-click #(when (> (count profiles) 1)
                             (rf/dispatch [:profile/delete @editing])
                             (reset! editing (first (keys (dissoc profiles @editing)))))}
               "Delete Profile"]]]]])))))

