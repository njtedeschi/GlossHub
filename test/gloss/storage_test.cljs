(ns gloss.storage-test
  "Reading and writing the reader's saved data (gloss.app.storage), against
  an in-memory localStorage: Node has none."
  (:require [cljs.reader :as reader]
            [cljs.test :refer [deftest is testing]]
            [clojure.string :as str]
            [gloss.app.state :as state]
            [gloss.app.storage :as storage]
            [gloss.model :as model]
            [gloss.parse :as parse]))

(defn- with-storage
  "Calls `f` with a localStorage holding `items` ({key value}) installed,
  and returns what `f` returns. `fail?`, a function of the key, makes
  setItem throw as a full storage does."
  ([items f] (with-storage items (constantly false) f))
  ([items fail? f]
   (let [store (atom items)
         ls #js {:getItem (fn [k] (get @store k))
                 :setItem (fn [k v]
                            (when (fail? k) (throw (js/Error. "QuotaExceededError")))
                            (swap! store assoc k (str v)))
                 :items (fn [] @store)}]
     (js/Object.defineProperty js/globalThis "localStorage" #js {:value ls :configurable true})
     (try (f) (finally (js-delete js/globalThis "localStorage"))))))

(defn- stored
  "Everything in the installed localStorage: {key value}."
  []
  (.items js/localStorage))

(defn- saved
  "Saved data `m`, as storage holds it."
  [m]
  {storage/storage-key (pr-str m)})

(defn- loading
  "What load-saved does with `items` in storage: [:ok state] or [:error
  message]."
  [items]
  (with-storage items
    #(try [:ok (storage/load-saved)]
          (catch :default e [:error (ex-message e)]))))

;; ---------------------------------------------------------------------------
;; Loading

(deftest nothing-saved
  (is (= [:ok nil] (loading {})))
  (testing "or nothing worth keeping"
    (is (= [:ok nil] (loading (saved {}))))
    (is (= [:ok nil] (loading (saved {:format 2 :docs {} :overrides {}}))))))

(deftest data-that-cant-be-read-is-not-loaded
  (doseq [[what raw] [["cut off" "{:docs {\"d1\" \"\\\\title Mine\""]
                      ["not a map" "[:docs]"]
                      ["texts that aren't a map" (pr-str {:docs ["\\title Mine"]})]
                      ["edited texts that aren't a map" (pr-str {:docs {} :overrides "x"})]]]
    (testing what
      (is (= [:error "The saved data can't be read."] (loading {storage/storage-key raw}))
          "an error, so that the data isn't overwritten unawares"))))

(deftest settings-count-without-texts
  (is (= :large (get-in (second (loading (saved {:format 2 :prefs {:text-size :large}}))) [:prefs :text-size])))
  (is (= false (get-in (second (loading (saved {:format 2 :view {:ruby false}}))) [:view :ruby]))))

(deftest loading-cleans-what-it-reads
  (let [[_ s] (loading (saved {:format 2
                               :docs {"d1" "\\title Mine\n\\igt\n\\text a\n" "d2" 42}
                               :view {:ruby "yes" :gloss :none}
                               :override-bases []}))]
    (is (= ["d1"] (keys (:docs s))) "only texts")
    (is (= "Mine" (model/meta-of (get-in s [:docs "d1"]) :title)))
    (is (= [true :none] ((juxt :ruby :gloss) (:view s))) "a setting of the wrong kind is the default")
    (is (= {} (:override-bases s)))
    (is (= {} (:ui s)))
    (is (= storage/save-format (:format s)))))

;; ---------------------------------------------------------------------------
;; Saving

(def ^:private a-state
  (let [doc (:doc (parse/parse-document "\\title Mine\n\\igt\n\\text a\n"))]
    (assoc (state/initial-state) :docs {"d1" doc} :order ["d1"])))

(deftest a-save-is-written-once-and-reads-back
  (with-storage {}
    (fn []
      (storage/save! (assoc a-state :order []))
      (storage/save! a-state)
      (is (empty? (stored)) "not yet: changes in quick succession are written once")
      (storage/flush!)
      (is (= ["d1"] (:order (reader/read-string (get (stored) storage/storage-key)))) "the latest")
      (is (= "Mine" (model/meta-of (get-in (storage/load-saved) [:docs "d1"]) :title)))
      (storage/flush!)
      (is (= 1 (count (stored))) "nothing more to write"))))

(deftest a-save-dropped-is-not-written
  (with-storage {}
    (fn []
      (storage/save! a-state)
      (storage/drop-pending!)
      (storage/flush!)
      (is (empty? (stored))))))

(deftest a-failed-save-is-shown-until-one-succeeds
  (let [before @state/state
        full? (atom true)
        log-error (.-error js/console)]
    ;; The failure is logged; keep the expected one out of the test output.
    (set! (.-error js/console) (fn [& _]))
    (try
      (with-storage {} (fn [_] @full?)
        (fn []
          (storage/save! a-state)
          (storage/flush!)
          (is (get-in @state/state [:status :save-failed?]))
          (reset! full? false)
          (storage/save! a-state)
          (storage/flush!)
          (is (not (get-in @state/state [:status :save-failed?])))
          (is (contains? (stored) storage/storage-key))))
      (finally
        (set! (.-error js/console) log-error)
        (reset! state/state before)))))

(deftest unreadable-data-is-backed-up
  (let [raw "{:docs {\"d1\" \"\\\\title Mine\""]
    (with-storage {storage/storage-key raw}
      (fn []
        (let [k (storage/back-up-saved!)]
          (is (str/starts-with? k (str storage/storage-key "-backup-")))
          (is (= raw (get (stored) k)))
          (is (= raw (get (stored) storage/storage-key)) "and left where it was"))))
    (is (nil? (with-storage {} storage/back-up-saved!)) "nothing to back up")))
