(ns tutor.views.blackboard
  (:require [re-frame.core :as rf]
            ["markdown-it" :as MarkdownIt]))

(defonce md (MarkdownIt.))

(defn render-markdown [content]
  [:div.md-content
   {:dangerouslySetInnerHTML {:__html (.render md (or content ""))}}])

(defn board-section-view [{:keys [name content]}]
  [:div.board-section
   (when name [:h3.section-heading name])
   [render-markdown content]])

(defn blackboard-panel []
  (let [sections @(rf/subscribe [:board-sections])]
    [:div.blackboard-panel
     [:div.board-header
      [:h2 "Blackboard"]]
     [:div.board-content
      (if (seq sections)
        (for [[idx section] (map-indexed vector sections)]
          ^{:key idx}
          [board-section-view section])
        [:p.board-empty "The board is empty. Start a conversation and your tutor will write here."])]]))
