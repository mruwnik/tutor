(ns tutor.views.app
  (:require [re-frame.core :as rf]))

(defn root []
  (let [app-state @(rf/subscribe [:app-state])]
    (case app-state
      :needs-setup [:div.setup-container
                    [:h1 "Language Tutor"]
                    [:p "Setup coming soon..."]]
      :ready       [:div.app-container
                    [:p "App ready. Conversation UI coming soon..."]])))
