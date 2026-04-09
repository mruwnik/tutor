(ns tutor.views.settings
  (:require [reagent.core :as r]
            [re-frame.core :as rf]
            [tutor.util.tools :as tools]
            [tutor.util.provider :as provider]))

(def speed-options
  [["slow" "Slow — clear and deliberate"]
   ["normal" "Normal — conversational pace"]
   ["fast" "Fast — natural native speed"]])

(defn mcp-server-list [servers on-change]
  (let [new-server (r/atom {:url "" :token ""})]
    (fn [servers on-change]
      [:div.mcp-servers
       [:label.label "MCP Servers"]
       (for [[idx {:keys [url token]}] (map-indexed vector servers)]
         ^{:key idx}
         [:div.mcp-row
          [:div.mcp-info
           [:span.mcp-url url]
           (when token [:span.mcp-auth "authenticated"])]
          [:button.secondary.small
           {:on-click #(on-change (vec (concat (subvec servers 0 idx)
                                               (subvec servers (inc idx)))))}
           "\u00d7"]])
       [:div.mcp-add
        [:div.mcp-add-fields
         [:input {:type "text"
                  :placeholder "https://your-mcp-server.example.com"
                  :value (:url @new-server)
                  :on-change #(swap! new-server assoc :url (.. % -target -value))}]
         [:input {:type "password"
                  :placeholder "Auth token (optional)"
                  :value (:token @new-server)
                  :on-change #(swap! new-server assoc :token (.. % -target -value))}]]
        [:button.secondary
         {:on-click #(when (seq (:url @new-server))
                       (let [entry (cond-> {:url (:url @new-server)}
                                     (seq (:token @new-server))
                                     (assoc :token (:token @new-server)))]
                         (on-change (conj servers entry))
                         (reset! new-server {:url "" :token ""})))}
         "Add"]]])))

(defn tool-toggles [profile-id disabled-tools]
  [:div.tool-toggles
   [:label.label "Tools"]
   [:p.tool-hint "Disable tools you don't want the model to use."]
   (for [tool (tools/all-tool-definitions)]
     (let [tname (:name tool)
           disabled? (contains? disabled-tools tname)]
       ^{:key tname}
       [:label.tool-toggle
        [:input {:type "checkbox"
                 :checked (not disabled?)
                 :on-change #(let [new-set (if disabled?
                                             (disj disabled-tools tname)
                                             (conj (or disabled-tools #{}) tname))]
                               (rf/dispatch [:profile/update profile-id :disabled-tools new-set]))}]
        [:span.tool-name tname]
        [:span.tool-desc (:description tool)]]))])

(defn profile-editor [profile-id]
  (let [profile @(rf/subscribe [:profiles])
        p (get profile profile-id)
        effective-model (or (:model p) (get @(rf/subscribe [:global]) :model) "gpt-realtime")]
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
        [:label.label "Voice Override (optional)"]
        [:select {:value (or (:voice p) "")
                  :on-change #(let [v (.. % -target -value)]
                                (rf/dispatch [:profile/update profile-id :voice
                                              (when (seq v) v)]))}
         [:option {:value ""} "Use global default"]
         (for [v (provider/voices-for-model effective-model)]
           ^{:key v} [:option {:value v} v])]]
       [:div.field
        [:label.label "Model Override (optional)"]
        [:select {:value (or (:model p) "")
                  :on-change #(let [v (.. % -target -value)]
                                (rf/dispatch [:profile/update profile-id :model
                                              (when (seq v) v)]))}
         [:option {:value ""} "Use global default"]
         [:optgroup {:label "OpenAI"}
          (for [[val label _] (filter #(= :openai (nth % 2)) provider/model-options)]
            ^{:key val} [:option {:value val} label])]
         [:optgroup {:label "Google Gemini"}
          (for [[val label _] (filter #(= :gemini (nth % 2)) provider/model-options)]
            ^{:key val} [:option {:value val} label])]]]
       [:div.field
        [:label.label "Custom Instructions"]
        [:textarea {:value (:system-prompt p)
                    :on-change #(rf/dispatch [:profile/update profile-id :system-prompt (.. % -target -value)])}]]
       [:div.field
        [:label.label "OpenAI API Key Override (optional)"]
        [:input {:type "password"
                 :placeholder "Uses global key if empty"
                 :value (or (:openai-api-key p) "")
                 :on-change #(let [v (.. % -target -value)]
                               (rf/dispatch [:profile/update profile-id :openai-api-key
                                             (when (seq v) v)]))}]]
       [:div.field
        [:label.label "Google API Key Override (optional)"]
        [:input {:type "password"
                 :placeholder "Uses global key if empty"
                 :value (or (:google-api-key p) "")
                 :on-change #(let [v (.. % -target -value)]
                               (rf/dispatch [:profile/update profile-id :google-api-key
                                             (when (seq v) v)]))}]]
       [tool-toggles profile-id (or (:disabled-tools p) #{})]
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
              [:label.label "OpenAI API Key"]
              [:input {:type "password"
                       :value (:openai-api-key global)
                       :on-change #(rf/dispatch [:global/update :openai-api-key (.. % -target -value)])}]]
             [:div.field
              [:label.label "Google API Key"]
              [:input {:type "password"
                       :value (:google-api-key global)
                       :on-change #(rf/dispatch [:global/update :google-api-key (.. % -target -value)])}]]
             (let [effective-model (or (:model global) "gpt-realtime")]
               [:<>
                [:div.field
                 [:label.label "Default Voice"]
                 [:select {:value (or (:voice global) (provider/default-voice-for-model effective-model))
                           :on-change #(rf/dispatch [:global/update :voice (.. % -target -value)])}
                  (for [v (provider/voices-for-model effective-model)]
                    ^{:key v} [:option {:value v} v])]]
                [:div.field
                 [:label.label "Default Model"]
                 [:select {:value effective-model
                           :on-change #(rf/dispatch [:global/update :model (.. % -target -value)])}
                  [:optgroup {:label "OpenAI"}
                   (for [[val label _] (filter #(= :openai (nth % 2)) provider/model-options)]
                     ^{:key val} [:option {:value val} label])]
                  [:optgroup {:label "Google Gemini"}
                   (for [[val label _] (filter #(= :gemini (nth % 2)) provider/model-options)]
                     ^{:key val} [:option {:value val} label])]]]])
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
             [:div.profile-scroll
              (when @editing
                [profile-editor @editing])]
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
