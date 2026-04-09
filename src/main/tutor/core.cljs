(ns tutor.core
  (:require [reagent.dom :as rdom]
            [re-frame.core :as rf]
            [tutor.events]
            [tutor.subs]
            [tutor.fx.storage]
            [tutor.fx.idb]
            [tutor.util.provider]
            [tutor.fx.openai]
            [tutor.fx.gemini]
            [tutor.views.app :as app]))

(defn mount-root []
  (rf/clear-subscription-cache!)
  (rdom/render [app/root]
               (.getElementById js/document "app")))

(defn init []
  (rf/dispatch-sync [:initialize])
  (mount-root))
