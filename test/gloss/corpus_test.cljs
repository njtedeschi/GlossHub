(ns gloss.corpus-test
  "Every text of the corpus (gloss.corpus), written back and read again."
  (:require [cljs.test :refer [deftest is testing]]
            [gloss.corpus :as corpus]
            [gloss.model :as model]
            [gloss.parse :as parse]
            [gloss.serialize :as ser]))

(def ^:private reads-otherwise
  "The texts that read differently once written back, and why. (A text
  in version 1's commands, or with words left out of a \\morph tier, is
  written in the standard form, and reads the same.)"
  {"empty entries and a blank free translation"
   "a blank \\ft is read as an empty free translation, and not written"})

(defn- reading [source version]
  (model/without-ids (:doc (parse/parse-document source version))))

(deftest the-corpus-has-every-kind-of-text
  (let [names (set (map :name corpus/texts))]
    (is (apply distinct? (map :name corpus/texts)))
    (doseq [n ["fixture latin" "fixture hebrew" "fixture japanese" "published aeneid"]]
      (is (names n) n))
    (is (some #(= model/format-version (:version %)) corpus/texts) "the Markdown pages' examples")
    (is (every? names (keys reads-otherwise)))))

(deftest each-text-reads-the-same-once-written-back
  (doseq [{:keys [name source version]} corpus/texts
          :let [doc (:doc (parse/parse-document source version))
                again (reading (ser/document-source doc) nil)]]
    (testing name
      (if (contains? reads-otherwise name)
        (is (not= (model/without-ids doc) again) "listed as reading otherwise, but reads the same")
        (is (= (model/without-ids doc) again))))))

(deftest writing-a-written-text-changes-nothing
  ;; Even a text that reads otherwise is in its standard form once written.
  (doseq [{:keys [name source version]} corpus/texts
          :let [once (ser/document-source (:doc (parse/parse-document source version)))]]
    (testing name
      (is (= once (ser/document-source (:doc (parse/parse-document once))))))))
