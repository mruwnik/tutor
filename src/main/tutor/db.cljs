(ns tutor.db)

(def default-profile
  {:id nil
   :name ""
   :api-key nil
   :voice nil
   :model nil
   :topic ""
   :speed "normal"
   :system-prompt ""
   :mcp-servers []           ; [{:url "..." :token nil}]
   :disabled-tools #{}       ; set of tool name strings to exclude
   :user-level nil
   :created-at nil})

(def default-db
  {:global {:api-key nil
            :voice "verse"
            :model "gpt-realtime"
            :active-profile-id nil}
   :profiles {}
   :session {:status :disconnected
             :pc nil
             :dc nil
             :error nil}
   :conversation {:items []
                  :is-speaking false
                  :is-responding false}
   :board {:sections []}
   :vocab {:current-session []
           :by-profile {}}
   :ui {:show-settings false
        :show-vocab false
        :setup-step nil}})
