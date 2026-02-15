(ns tutor.util.tools)

(def board-write
  {:type "function"
   :name "board_write"
   :description "Write content to the blackboard visible to the student. Supports markdown (tables, lists, headers, emphasis), LaTeX math ($inline$ and $$display$$), and mermaid diagrams (```mermaid code blocks for flowcharts, sequence diagrams, state diagrams, ER diagrams, mindmaps). For x-y plots and charts, use board_chart instead."
   :parameters {:type "object"
                :properties {:content {:type "string"
                                       :description "Markdown content. Supports LaTeX math ($inline$ or $$display$$) and mermaid (```mermaid for flowcharts, sequence, state, ER, mindmap). Use board_chart for x-y plots."}
                             :section {:type "string"
                                       :description "Optional named section to append to"}}
                :required ["content"]}})

(def board-section
  {:type "function"
   :name "board_section"
   :description "Create or replace a named section on the blackboard. Use to organize content by topic."
   :parameters {:type "object"
                :properties {:name {:type "string"
                                    :description "Section name (e.g. 'conjugation', 'examples')"}
                             :content {:type "string"
                                       :description "Markdown content for this section. Supports LaTeX math and mermaid (flowcharts, sequence, state, ER, mindmap). Use board_chart for x-y plots."}}
                :required ["name" "content"]}})

(def board-clear
  {:type "function"
   :name "board_clear"
   :description "Clear the entire blackboard or a specific section."
   :parameters {:type "object"
                :properties {:section {:type "string"
                                       :description "Section name to clear. Omit to clear everything."}}}})

(def record-vocabulary
  {:type "function"
   :name "record_vocabulary"
   :description "Record a new word or phrase the student learned, asked about, or struggled with. Saves for spaced repetition review and displays on the blackboard."
   :parameters {:type "object"
                :properties {:word {:type "string"
                                    :description "Word or phrase in the target language"}
                             :translation {:type "string"
                                           :description "Translation in the student's native language"}
                             :context {:type "string"
                                       :description "Example sentence or context where it appeared"}}
                :required ["word" "translation"]}})

(def mark-reviewed
  {:type "function"
   :name "mark_reviewed"
   :description "Mark a vocabulary word as successfully reviewed during conversation. Call when the student correctly uses a word that was due for review."
   :parameters {:type "object"
                :properties {:word {:type "string"
                                    :description "The word that was reviewed"}
                             :quality {:type "integer"
                                       :description "Review quality 0-5. 5=perfect instant recall, 4=correct after thought, 3=correct with difficulty, 2=incorrect but remembered after hint, 1=barely remembered, 0=no recall"
                                       :minimum 0
                                       :maximum 5}}
                :required ["word" "quality"]}})

(def set-user-level
  {:type "function"
   :name "set_user_level"
   :description "Set the student's assessed language proficiency level. Call after evaluating their ability through conversation."
   :parameters {:type "object"
                :properties {:level {:type "string"
                                     :description "Proficiency level (e.g. A1, A2, B1, B2, C1, C2, or a free-form description)"}
                             :notes {:type "string"
                                     :description "Brief notes on strengths and weaknesses"}}
                :required ["level"]}})

(def board-chart
  {:type "function"
   :name "board_chart"
   :description "Display a chart or graph on the blackboard. Use for x-y plots, scatter plots, bar charts, line graphs, etc. Data is passed as structured JSON, not code."
   :parameters {:type "object"
                :properties {:type {:type "string"
                                    :enum ["line" "bar" "scatter" "pie" "doughnut" "radar" "bubble"]
                                    :description "Chart type"}
                             :title {:type "string"
                                     :description "Chart title"}
                             :labels {:type "array"
                                      :items {:type "string"}
                                      :description "X-axis labels (for line, bar). Omit for scatter/bubble."}
                             :datasets {:type "array"
                                        :items {:type "object"
                                                :properties {:label {:type "string"}
                                                             :data {:type "array"
                                                                    :items {}
                                                                    :description "Array of numbers, or array of {x,y} objects for scatter/bubble"}}
                                                :required ["data"]}
                                        :description "One or more data series"}
                             :x-label {:type "string"
                                       :description "X-axis label"}
                             :y-label {:type "string"
                                       :description "Y-axis label"}
                             :section {:type "string"
                                       :description "Optional board section to place the chart in"}}
                :required ["type" "datasets"]}})

(defn all-tool-definitions []
  [board-write board-section board-clear board-chart record-vocabulary mark-reviewed set-user-level])

(defn parse-function-call [output-item]
  {:name (:name output-item)
   :call-id (:call_id output-item)
   :args (js->clj (js/JSON.parse (:arguments output-item)) :keywordize-keys true)})
