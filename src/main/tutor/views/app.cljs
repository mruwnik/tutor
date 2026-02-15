(ns tutor.views.app
  (:require [re-frame.core :as rf]
            [tutor.views.setup :as setup]
            [tutor.views.conversation :as conversation]
            [tutor.views.blackboard :as blackboard]
            [tutor.views.settings :as settings]
            [tutor.views.vocab :as vocab]
            [tutor.views.profile-selector :as profile-selector]))

(defn top-bar []
  [:div.top-bar
   [:div.top-bar-left
    [profile-selector/profile-selector]]
   [:div.top-bar-right
    [:button.secondary {:on-click #(rf/dispatch [:set-ui :show-settings true])} "Settings"]
    [:button.secondary {:on-click #(rf/dispatch [:set-ui :show-vocab true])} "Vocab"]]])

(defn bottom-bar []
  (let [status @(rf/subscribe [:session-status])
        error (get @(rf/subscribe [:session]) :error)]
    [:div.bottom-bar
     (case status
       :disconnected [:div
                      [:button.primary {:on-click #(rf/dispatch [:connect])} "Start Conversation"]
                      (when error [:p.error-msg error])]
       :connecting   [:button.primary {:disabled true} "Connecting..."]
       :connected    [:button.secondary {:on-click #(rf/dispatch [:disconnect])} "End Conversation"]
       :error        [:div
                      [:p.error-msg error]
                      [:button.primary {:on-click #(rf/dispatch [:connect])} "Retry"]])]))

(defn root []
  (let [app-state @(rf/subscribe [:app-state])]
    (case app-state
      :needs-setup [setup/setup-wizard]
      :ready       [:<>
                    [:div.app-container
                     [top-bar]
                     [conversation/conversation-panel]
                     [blackboard/blackboard-panel]
                     [bottom-bar]]
                    [settings/settings-modal]
                    [vocab/vocab-panel]])))
