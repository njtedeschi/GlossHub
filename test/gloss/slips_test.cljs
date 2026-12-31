(ns gloss.slips-test
  "Parsing never fails (docs/format.md §1): half-typed input is the normal
  state while editing. Here each IGT of the corpus is written out and
  given slips of one character, as a reader typing in its source editor
  would make them; reading each, checking it, writing it out and reading
  that again must not throw."
  (:require [cljs.test :refer [deftest is]]
            [gloss.check :as check]
            [gloss.corpus :as corpus]
            [gloss.parse :as parse]
            [gloss.serialize :as ser]))

(defn- random
  "A source of numbers below `n`, the same at every run (a linear
  congruential generator from `seed`)."
  [seed]
  (let [state (atom seed)]
    (fn [n]
      (swap! state #(mod (+ (* % 1103515245) 12345) 2147483648))
      (mod (quot @state 65536) n))))

(def ^:private typed
  "What a slip adds: the syntax's own marks, mostly, and a letter."
  ["-" "=" "~" "<" ">" "[" "]" "(" ")" "{" "}" "|" "\\" "*" "_" " " "\n" "+" "#" "@" "'" "x" "‿"])

(defn- slip
  "`s` with one character removed, added or replaced, at a random place."
  [rnd s]
  (let [i (rnd (count s))
        c (typed (rnd (count typed)))]
    (case (rnd 3)
      0 (str (subs s 0 i) (subs s (inc i)))
      1 (str (subs s 0 i) c (subs s i))
      (str (subs s 0 i) c (subs s (inc i))))))

(def ^:private per-igt 60)

(defn- what-throws
  "The stage that throws on `source`, with its message, or nil."
  [source]
  (try
    (let [{:keys [igts]} (parse/parse-igts source)
          doc {:igts igts}]
      (try
        (doall (mapcat #(check/check-igt doc %) igts))
        (let [printed (mapv ser/igt-block igts)]
          (try (doall (map parse/parse-igts printed)) nil
               (catch :default e [:reading-what-was-written (ex-message e)])))
        (catch :default e [:checking-or-writing (ex-message e)])))
    (catch :default e [:reading (ex-message e)])))

(deftest slips-in-an-igts-source-never-throw
  (let [rnd (random 20261207)
        sources (for [{:keys [source version]} corpus/texts
                      igt (:igts (:doc (parse/parse-document source version)))
                      :let [block (ser/igt-block igt)]
                      _ (range per-igt)]
                  (slip rnd block))
        thrown (keep (fn [s] (when-let [t (what-throws s)] [s t])) sources)]
    (is (< 3000 (count sources)))
    (is (empty? thrown) (pr-str (take 3 thrown)))))
