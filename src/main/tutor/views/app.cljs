(ns tutor.views.app
  (:require [re-frame.core :as rf]
            [tutor.views.setup :as setup]))

(defn root []
  (let [app-state @(rf/subscribe [:app-state])]
    (case app-state
      :needs-setup [setup/setup-wizard]
      :ready       [:div.app-container
                    [:p "App ready. Conversation UI coming soon..."]])))
