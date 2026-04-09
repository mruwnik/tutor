(ns tutor.db)

(def default-profile
  {:id nil
   :name ""
   :openai-api-key nil
   :google-api-key nil
   :voice nil
   :model nil
   :topic ""
   :speed "normal"
   :system-prompt ""
   :mcp-servers []
   :disabled-tools #{}
   :user-level nil
   :created-at nil})

(def default-db
  {:global {:openai-api-key nil
            :google-api-key nil
            :voice "verse"
            :model "gpt-realtime"
            :active-profile-id nil}
   :profiles {}
   :session {:status :disconnected
             :provider nil
             :conn nil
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
