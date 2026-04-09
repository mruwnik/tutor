(ns tutor.util.provider-test
  (:require [cljs.test :refer-macros [deftest is testing]]
            [tutor.util.provider :as provider]))

(deftest test-model->provider
  (testing "OpenAI models"
    (is (= :openai (provider/model->provider "gpt-realtime")))
    (is (= :openai (provider/model->provider "gpt-realtime-mini"))))
  (testing "Gemini models"
    (is (= :gemini (provider/model->provider "gemini-3.1-flash-live-preview")))
    (is (= :gemini (provider/model->provider "gemini-2.5-flash-native-audio-preview"))))
  (testing "Unknown defaults to openai"
    (is (= :openai (provider/model->provider "unknown-model")))))

(deftest test-tools->gemini-format
  (testing "Converts OpenAI tool format to Gemini functionDeclarations"
    (let [tools [{:type "function"
                  :name "board_write"
                  :description "Write to board"
                  :parameters {:type "object"
                               :properties {:content {:type "string"}}
                               :required ["content"]}}]
          result (provider/tools->gemini-format tools)]
      (is (= 1 (count (:functionDeclarations result))))
      (is (= "board_write" (-> result :functionDeclarations first :name)))
      (is (nil? (-> result :functionDeclarations first :type))
          "Should strip :type from tool definitions"))))

(deftest test-voices-for-model
  (testing "Returns OpenAI voices for OpenAI models"
    (is (some #(= "verse" %) (provider/voices-for-model "gpt-realtime"))))
  (testing "Returns Gemini voices for Gemini models"
    (is (some #(= "Aoede" %) (provider/voices-for-model "gemini-3.1-flash-live-preview")))))

(deftest test-default-voice-for-model
  (testing "OpenAI default"
    (is (= "verse" (provider/default-voice-for-model "gpt-realtime"))))
  (testing "Gemini default"
    (is (= "Aoede" (provider/default-voice-for-model "gemini-3.1-flash-live-preview")))))
