(ns tutor.views.blackboard
  (:require [reagent.core :as r]
            [re-frame.core :as rf]
            ["markdown-it" :as MarkdownIt]
            ["mermaid" :default mermaid]
            ["chart.js/auto" :as Chart]))

(defonce md (MarkdownIt.))

(defonce _mermaid-init
  (do (.initialize mermaid
                   #js {:startOnLoad false
                        :theme "dark"
                        :themeVariables #js {:primaryColor "#533483"
                                             :primaryTextColor "#e0e0e0"
                                             :primaryBorderColor "#2a2a4a"
                                             :lineColor "#8888aa"
                                             :secondaryColor "#0f3460"
                                             :tertiaryColor "#1a1a2e"}})
      true))

(defn- render-one-mermaid [container id]
  (let [src (.-textContent container)]
    (-> (.render mermaid id src)
        (.then (fn [^js result]
                 (set! (.-innerHTML container) (.-svg result))))
        (.catch (fn [_]
                  (set! (.-className container) "mermaid-error")
                  (set! (.-textContent container) src))))))

(defn- render-mermaid-blocks [node]
  (when node
    (let [blocks (.querySelectorAll node "code.language-mermaid")]
      (doseq [i (range (.-length blocks))]
        (let [code-el (.item blocks i)
              pre-el (.-parentElement code-el)
              src (.-textContent code-el)
              container (js/document.createElement "div")]
          (set! (.-className container) "mermaid")
          (set! (.-textContent container) src)
          (.replaceWith pre-el container))))
    (let [divs (.querySelectorAll node ".mermaid")]
      (doseq [i (range (.-length divs))]
        (let [el (.item divs i)]
          (render-one-mermaid el (str "mermaid-" (random-uuid))))))))

(defn- typeset-mathjax [node]
  (when (and node js/window.MathJax js/window.MathJax.typesetPromise)
    (.typesetPromise js/window.MathJax #js [node])))

(defn- post-process [node]
  (render-mermaid-blocks node)
  (typeset-mathjax node))

(defn render-markdown [content]
  (let [ref (atom nil)]
    (r/create-class
     {:display-name "render-markdown"
      :component-did-mount  (fn [_] (post-process @ref))
      :component-did-update (fn [_] (post-process @ref))
      :reagent-render
      (fn [content]
        [:div.md-content
         {:ref #(reset! ref %)
          :dangerouslySetInnerHTML {:__html (.render md (or content ""))}}])})))

(def chart-colors
  ["#e94560" "#4ecca3" "#533483" "#e0e0e0" "#8888aa" "#0f3460"])

(defn- build-chart-config [{:keys [type title labels datasets x-label y-label]}]
  (let [with-colors (map-indexed
                     (fn [i ds]
                       (let [color (nth chart-colors (mod i (count chart-colors)))]
                         (cond-> {:label (:label ds)
                                  :data (clj->js (:data ds))
                                  :borderColor color
                                  :backgroundColor (if (#{"line" "scatter" "bubble" "radar"} type)
                                                     (str color "40")
                                                     color)}
                           (= "line" type) (assoc :tension 0.3))))
                     datasets)]
    {:type type
     :data (cond-> {:datasets (vec with-colors)}
             labels (assoc :labels labels))
     :options {:responsive true
               :maintainAspectRatio true
               :plugins {:title (when title {:display true :text title :color "#e0e0e0"})
                         :legend {:labels {:color "#e0e0e0"}}}
               :scales (when (#{"line" "bar" "scatter" "bubble"} type)
                         (cond-> {:x {:ticks {:color "#8888aa"}
                                      :grid {:color "#2a2a4a"}}
                                  :y {:ticks {:color "#8888aa"}
                                      :grid {:color "#2a2a4a"}}}
                           x-label (assoc-in [:x :title] {:display true :text x-label :color "#e0e0e0"})
                           y-label (assoc-in [:y :title] {:display true :text y-label :color "#e0e0e0"})))}}))

(defn render-chart [chart-data]
  (let [chart-instance (atom nil)
        canvas-ref (atom nil)
        create-chart (fn [data]
                       (when @canvas-ref
                         (when @chart-instance (.destroy @chart-instance))
                         (let [config (build-chart-config data)]
                           (reset! chart-instance (Chart/Chart. @canvas-ref (clj->js config))))))]
    (r/create-class
     {:display-name "render-chart"
      :component-did-mount
      (fn [_] (create-chart chart-data))
      :component-did-update
      (fn [this]
        (let [new-data (second (r/argv this))]
          (create-chart new-data)))
      :component-will-unmount
      (fn [_] (when @chart-instance (.destroy @chart-instance)))
      :reagent-render
      (fn [_] [:div.chart-container [:canvas {:ref #(reset! canvas-ref %)}]])})))

(defn board-section-view [{:keys [name content chart]}]
  [:div.board-section
   (when name [:h3.section-heading name])
   (cond
     chart   [render-chart chart]
     content [render-markdown content])])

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
