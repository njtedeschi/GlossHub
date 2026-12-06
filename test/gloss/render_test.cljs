(ns gloss.render-test
  (:require [cljs.test :refer [deftest is testing]]
            [clojure.string :as str]
            [gloss.app.state :as state]
            [gloss.fixtures :as fx]
            [gloss.parse :as parse]
            [gloss.render :as render]))

;; ---------------------------------------------------------------------------
;; Reading hiccup

(defn- parsed
  "The document `src` parses to, which must have no problems."
  [src]
  (let [{:keys [doc diagnostics]} (parse/parse-document src)]
    (assert (empty? diagnostics) (pr-str diagnostics))
    doc))

(defn- reading
  "The render context of a reading page for `doc`, with the default
  display settings changed by `view`."
  ([doc] (reading doc {}))
  ([doc view] (assoc (render/context doc (merge state/default-view view) {}) :read? true)))

(defn- editing
  "The render context of the editor for `doc`, with edit state `ui`."
  ([doc] (editing doc {}))
  ([doc ui] (render/context doc state/default-view ui)))

(defn- body
  "IGT `i` of `doc` as read, with `view`."
  ([doc i] (body doc i {}))
  ([doc i view] (let [ctx (reading doc view)] (render/igt-body ctx (get-in ctx [:doc :igts i]) {}))))

(defn- element? [h] (and (vector? h) (keyword? (first h))))

(defn- attrs [el] (when (map? (second el)) (second el)))

(defn- tag
  "An element's tag name, without its classes: \"span\"."
  [el]
  (first (str/split (name (first el)) #"\.")))

(defn- classes
  "An element's classes, from its tag and its :class."
  [el]
  (into (set (rest (str/split (name (first el)) #"\.")))
        (filter string? (flatten [(:class (attrs el))]))))

(defn- select
  "Every element of hiccup `h` (itself included) with class `cls`, or for
  which `cls` is true when it is a function, in document order."
  [h cls]
  (let [pred (if (fn? cls) cls #(contains? (classes %) cls))]
    (cond
      (element? h) (concat (when (pred h) [h]) (mapcat #(select % pred) (rest h)))
      (or (seq? h) (vector? h)) (mapcat #(select % pred) h)
      :else [])))

(defn- texts
  "The text in hiccup `h`, in order, without the metrical marks drawn over
  it."
  [h]
  (cond
    (string? h) [h]
    (number? h) [(str h)]
    (and (element? h) (contains? (classes h) "mark")) []
    (element? h) (mapcat texts (if (attrs h) (drop 2 h) (rest h)))
    (or (seq? h) (vector? h)) (mapcat texts h)
    :else []))

(defn- text [h] (apply str (texts h)))

(defn- all-of
  "Whether an element has every class in `cs`."
  [& cs]
  (fn [el] (every? (classes el) cs)))

(defn- rows
  "Each word's cell in row `row` in hiccup `h`."
  [h row]
  (select h #(and (= :span.row (first %)) (contains? (classes %) row))))

(defn- row-cells
  "The text of each cell of row `row` in hiccup `h`."
  [h row]
  (map text (rows h row)))

(defn- text-cells
  "The text of each word's \\text cell in `h`."
  [h]
  (map text (select h #(= :span.row.text (first %)))))

;; ---------------------------------------------------------------------------
;; Display settings

(deftest group-switches
  (let [v {:orthography-group true :translit true :ruby true
           :scansion-group false :marks true :syllables true
           :glossing-group true :morph-breaks true :gloss :grammatical :wgloss true :pos :class
           :marking-group true :stems :underline :color false
           :commentary-group false :free :side :notes :below}
        e (render/effective-view v)]
    (is (= [false false] [(:scansion e) (:syllables e)]))
    (is (= [:grammatical :class true :underline] [(:gloss e) (:pos e) (:wgloss e) (:stems e)]))
    (is (= [false false] [(:free e) (:notes e)]))
    (let [e (render/effective-view (assoc v :commentary-group true))]
      (is (= [true true true false] [(:free e) (:free-side? e) (:notes e) (:notes-side? e)])))
    (testing "each group's switch hides its own settings only"
      (is (= [:none :none false false true] (let [e (render/effective-view (assoc v :glossing-group false))]
                                              [(:gloss e) (:pos e) (:wgloss e) (:morph-breaks e) (:translit e)])))
      (is (= [false false :grammatical] (let [e (render/effective-view (assoc v :orthography-group false))]
                                          [(:translit e) (:ruby e) (:gloss e)])))
      (is (= [:none false true] (let [e (render/effective-view (assoc v :marking-group false :color true))]
                                  [(:stems e) (:color e) (:wgloss e)]))))))

;; ---------------------------------------------------------------------------
;; Scansion and sublines

(def ^:private aeneid
  "A scanned line in two sublines, with a note on its last word."
  (str "\\igt\n\\scan _ u u ' _ _ ' _\n"
       "\\text arma virum + cano\n  \\syl ar-ma vi-rum ca-no\n"
       "\\glmorph arms man sing\n\\note[cano] {cano} The poet.\n"))

(deftest scansion-over-sublines
  (let [h (body (parsed aeneid) 0)
        [scan-line] (select h "scan-line")
        subs (select h "subline")]
    (testing "the whole line is shown first, unbroken, with its marks"
      (is (contains? (classes (first (select scan-line "words"))) "scanned"))
      (is (= ["–" "⏑" "⏑" "–" "–" "–"] (map second (select scan-line "mark"))))
      (is (= ["arma" "virum" "cano"] (text-cells scan-line)))
      (is (empty? (row-cells scan-line "glmorph")) "only the text")
      (is (empty? (select scan-line "note-mark")) "notes are marked in the sublines"))
    (testing "the sublines below carry the glosses, without marks"
      (is (= ["a" "b"] (map #(text (first (select % "sub-label"))) subs)))
      (is (= [["arms" "man"] ["sing"]] (map #(row-cells % "glmorph") subs)))
      (is (empty? (select subs "mark")))
      (is (not-any? #(contains? (classes %) "scanned") (select subs "words")))
      (is (= [[] ["1"]] (map #(map text (select % "note-mark")) subs)))))
  (testing "without sublines, the marks are over the one line"
    (let [h (body (parsed (str/replace aeneid " + " " ")) 0)]
      (is (empty? (select h "scan-line")))
      (is (contains? (classes (first (select h "words"))) "scanned"))
      (is (= 6 (count (select h "mark"))))))
  (testing "with the marks hidden, there is no scansion line"
    (let [h (body (parsed aeneid) 0 {:marks false})]
      (is (empty? (select h "scan-line")))
      (is (empty? (select h "mark")))
      (is (= 2 (count (select h "subline")))))))

(deftest scansion-over-the-transliteration
  (let [doc (parsed "\\igt\n\\scan _ u\n\\text אב\n\\text[translit] aba\n  \\syl[translit] a-ba\n")]
    (testing "a text without syllables is scanned on its transliteration"
      (let [h (body doc 0)]
        (is (contains? (classes (first (select h "words"))) "scanned-translit"))
        (is (= [["–" "⏑"]] (map #(map second (select % "mark")) (rows h "translit")))))
      (is (= ["a·ba"] (row-cells (body doc 0 {:morph-breaks false :syllables true}) "translit"))))
    (testing "but not while the transliteration is hidden"
      (let [h (body doc 0 {:translit false})]
        (is (empty? (select h "mark")))
        (is (not-any? #(some #{"scanned" "scanned-translit"} (classes %)) (select h "words")))))))

(deftest metrical-marks
  (let [doc (parsed fx/latin)
        h (body doc 0)]
    (is (= 5 (count (select h "foot-bar"))))
    (is (= 1 (count (select h "caesura-bar"))))
    (is (= 15 (count (select h "mark")))))
  (testing "an elided syllable, and the syllable it runs into"
    (let [doc (parsed fx/latin)]
      (is (= ["-e"] (map text (select (body doc 2) "elided"))))
      (is (seq (select (body doc 2) "tie-in")))
      (is (empty? (select (body doc 2 {:marks false}) "elided")) "only while scanning")
      (is (empty? (select (body doc 2 {:marks false}) "tie-in"))))))

;; ---------------------------------------------------------------------------
;; The pieces of a word

(deftest separators-joints-and-zeros
  (let [doc (parsed "\\igt\n\\text well-known puer\n  \\morph well-know-n [(puer)]-\\0\n")]
    (testing "with morpheme breaks: separators and the zero morpheme, not the text's hyphen"
      (is (= ["well-know-n" "puer-Ø"] (text-cells (body doc 0)))))
    (testing "without: the word as written"
      (is (= ["well-known" "puer"] (text-cells (body doc 0 {:morph-breaks false})))))))

(deftest syllable-dots
  (let [doc (parsed fx/latin)
        nauta #(first (text-cells (body doc 0 %)))]
    (is (= "Naut-a" (nauta {})))
    (is (= "Nau·ta" (nauta {:syllables true :morph-breaks false})))
    (is (= "Nau·t-a" (nauta {:syllables true})) "a break takes the place of a dot")))

(deftest stems-and-roots
  (let [doc (parsed fx/hebrew)
        marked (fn [view cls] (map text (select (body doc 2 view) (all-of "pc" cls))))]
    (testing "letters"
      (is (= ["כָּ" "תַ" "ב" "k" "t" "v"] (marked {} "root-double")))
      (is (= ["k" "t" "v"] (take-last 3 (marked {:roots :bold} "root-bold"))))
      (is (empty? (marked {:roots :none} "root-double")))
      (is (= ["=yeled" "כָּ" "תַ" "ב" "k" "a" "t" "a" "v" "sefer"] (marked {} "stem-underline")))
      (is (seq (marked {:stems :bold} "stem-bold")))
      (is (empty? (marked {:stems :none} "stem-underline"))))
    (testing "a morpheme's gloss is marked as the morpheme is"
      (is (= ["write\\pst.3sg.m"] (map text (select (body doc 2) (all-of "gp" "stem-underline"))))))))

(deftest root-glosses
  (let [root-of (fn [doc] (map text (select (rows (body doc 0) "glmorph") "root-double")))
        katav (fn [morph & [gloss]]
                (parsed (str "\\igt\n\\text katav\n  \\morph [" morph "]\n\\glmorph " (or gloss "write.PST") "\n")))]
    (testing "up to a backslash"
      (is (= ["write"] (map text (select (rows (body (parsed fx/hebrew) 2) "glmorph") "root-double")))))
    (testing "all of it when the morpheme is all root"
      (is (= ["write.pst"] (root-of (katav "(katav)")))))
    (testing "up to the first abbreviation when it is root and pattern"
      (is (= ["write"] (root-of (katav "(k)a(t)a(v)"))))
      (is (= ["write.pst"] (row-cells (body (katav "(k)a(t)a(v)") 0) "glmorph"))))
    (testing "all of it when it is root and pattern but its gloss has no abbreviation"
      (is (= ["write"] (root-of (katav "(k)a(t)a(v)" "write")))))))

;; ---------------------------------------------------------------------------
;; Glosses

(deftest grammatical-only-keeps-the-morphemes-apart
  (let [doc (parsed (str "\\abbr ACTFOC actor focus\n\\igt\n\\text poexali bumibili zz cause\n"
                         "  \\morph poexa-l-i b<um>i~bili zz cause\n"
                         "\\glmorph go-PST-PL <ACTFOC>IPFV~buy 1SG.DAT cause-ACC.PL"))]
    (is (= ["pst-pl" "<actfoc>ipfv" "1sg.dat" "acc.pl"]
           (row-cells (body doc 0 {:gloss :grammatical}) "glmorph")))))

(deftest grammatical-only-needs-abbreviations
  (let [doc (parsed "\\igt\n\\text puer\n\\glmorph boy\n")]
    (is (= ["boy"] (row-cells (body doc 0 {:gloss :grammatical}) "glmorph"))
        "a text with no abbreviations shows its glosses in full")))

(deftest a-lowercase-n-stays-lowercase
  (let [h (body (parsed "\\igt\n\\text ab\n  \\morph a-b\n\\glmorph 3nSG-be.NPST") 0)]
    (is (= [[:span.lower "n"]] (select h "lower")))
    (is (= ["3nsg-be.npst"] (row-cells h "glmorph")))))

(deftest gloss-brackets-and-infixes
  (let [doc (parsed fx/latin)]
    (is (= "boy[nom.sg]" (first (row-cells (body doc 3) "glmorph"))))
    (is (= "conquer<prs>-3pl" (last (row-cells (body doc 4) "glmorph"))))))

(deftest abbreviations
  (let [doc (parsed fx/latin)
        [nom] (select (body doc 0) "gram")]
    (is (= ["nom" "nominative" {:color "#929084"}]
           [(text nom) (:title (attrs nom)) (:style (attrs nom))]))
    (is (nil? (:style (attrs (first (select (body doc 0 {:color false}) "gram"))))))
    (testing "the letters of a colored morpheme take its color"
      (is (= [nil nil {:color "#929084"}] (map (comp :style attrs) (take 3 (select (body doc 0) "pc"))))
          "Naut-a: only -a is NOM.SG")))
  (testing "one not in the vocabulary is flagged"
    (let [[g] (select (body (parsed "\\igt\n\\text a\n\\glmorph ZZQ\n") 0) "gram")]
      (is (contains? (classes g) "unknown"))
      (is (= "not in the glossing vocabulary" (:title (attrs g)))))))

(deftest gloss-mismatch
  (let [{:keys [doc]} (parse/parse-document "\\igt\n\\text ab\n  \\morph a-b\n\\glmorph x-y-z\n")
        h (body doc 0)]
    (is (contains? (classes (first (rows h "glmorph"))) "mismatch"))
    (is (= ["-z"] (map text (select h (all-of "gp" "mismatch"))))
        "the gloss morpheme without a morpheme")))

(deftest parts-of-speech
  (let [doc (parsed fx/latin)]
    (is (empty? (rows (body doc 0) "pos")) "hidden by default")
    (is (= ["N" "V" "N" "V" "Conj" "N" "V"] (row-cells (body doc 0 {:pos :class}) "pos")))
    (is (= "V.intr" (second (row-cells (body doc 0 {:pos :full}) "pos"))))
    (is (= "N=Conj" (nth (row-cells (body doc 1 {:pos :class}) "pos") 2)) "one tag per clitic"))
  (let [h (body (parsed "\\igt\n\\text a\n\\pos Zzz\n") 0 {:pos :class})]
    (is (= ["Zzz"] (map text (select h "unknown"))))
    (is (= "unknown: Zzz" (:title (attrs (first (select h "pos-tag"))))))))

;; ---------------------------------------------------------------------------
;; Ruby and transcriptions

(deftest ruby-readings
  (let [doc (parsed fx/japanese)
        h (body doc 0)
        readings (fn [rubies] (map text (select rubies #(= :rt.rt (first %)))))
        rubies (select h #(= "ruby" (tag %)))]
    (is (contains? (classes (first (select h "words"))) "has-ruby"))
    (testing "words without a reading get an invisible one, so the row stays level"
      (is (= ["に" "が"] (map #(text (second %)) (filter #(contains? (classes %) "strut") rubies))))
      (is (= ["う" "う"] (readings (filter #(contains? (classes %) "strut") rubies)))
          "a character of a real reading, for its font"))
    (is (= ["あお" "ぞら" "しろ" "くも" "う"] (readings (remove #(contains? (classes %) "strut") rubies))))
    (testing "hidden"
      (let [h (body doc 0 {:ruby false})]
        (is (empty? (select h "rb")))
        (is (not (contains? (classes (first (select h "words"))) "has-ruby"))))))
  (testing "a reading's tone number is a superscript"
    (let [h (body (parsed "\\igt\n\\text {學|hok6}\n") 0)]
      (is (= [[:sup.tone "6"]] (select h "tone")))
      (is (= "hok6" (text (first (select h "rt"))))))))

(deftest transcriptions
  (let [doc (parsed fx/japanese)]
    (is (= "/aozora/" (first (row-cells (body doc 0) "phonemic"))))
    (is (= "[aozoɾa]" (first (row-cells (body doc 0) "phonetic"))))
    (is (empty? (rows (body doc 0 {:phonemic false}) "phonemic")))))

;; ---------------------------------------------------------------------------
;; Free translations and notes

(defn- placed
  "Where Latin IGT 1's free translation and notes are drawn with `view`:
  {:main [...] :side [...]}."
  [view]
  (let [h (body (parsed fx/latin) 0 view)
        where (fn [h] (vec (concat (when (seq (select h "free")) [:free])
                                   (when (seq (select h #(= :ol.notes (first %)))) [:notes]))))]
    {:main (where (select h "igt-main")) :side (where (select h "igt-side"))
     :with-side? (contains? (classes h) "with-side")}))

(deftest placement
  (is (= {:main [:free :notes] :side [] :with-side? false} (placed {})))
  (is (= {:main [] :side [:free :notes] :with-side? true} (placed {:free :side :notes :side})))
  (is (= {:main [:free] :side [:notes] :with-side? true} (placed {:notes :side})))
  (is (= {:main [:free] :side [] :with-side? false} (placed {:notes :end})))
  (is (= {:main [] :side [] :with-side? false} (placed {:free :none :notes :none})))
  (is (= {:main [] :side [] :with-side? false} (placed {:commentary-group false}))))

(deftest note-marks
  (let [doc (parsed fx/latin)
        [mark] (select (body doc 0) "note-mark")]
    (is (= "1" (text mark)))
    (is (= "Two clauses joined by *et*. (click to highlight its words)" (:title (attrs mark))))
    (is (= [:note/highlight "coord"] (get-in (attrs mark) [:on :click])))
    (is (empty? (select (body doc 0 {:notes :none}) "note-mark")))
    (let [ctx (assoc (reading doc) :hl-keys #{"coord"})]
      (is (contains? (classes (first (select (render/igt-body ctx (first (:igts doc)) {}) "note-mark"))) "active")))))

(deftest notes-under-an-igt
  (let [doc (parsed "\\igt\n\\text a b\n\\note[second] {b} On b.\n\\note[first] {a} On a.\n")
        notes (fn [ctx] (select (render/igt-body ctx (first (:igts doc)) {}) #(= :li (first %))))]
    (testing "in number order, and clickable when reading"
      (let [lis (notes (reading doc))]
        (is (= ["1.On a." "2.On b."] (map text lis)))
        (is (= [:note/highlight "first"] (get-in (attrs (first lis)) [:on :click])))))
    (testing "when editing, the number highlights and the text is edited"
      (let [[li] (notes (editing doc))
            [n] (select li "note-n")
            [t] (select li "note-text")]
        (is (nil? (:on (attrs li))))
        (is (= [:note/highlight "first"] (get-in (attrs n) [:on :click])))
        (is (= [:edit/start {:igt (:id (first (:igts doc))) :row "note" :note "first"}]
               (get-in (attrs t) [:on :click])))))
    (testing "the one being edited is an input"
      (let [ui {:editing {:igt (:id (first (:igts doc))) :row "note" :note "first"} :draft "On a!"}]
        (is (= ["On a!"] (map #(:value (attrs %)) (select (notes (editing doc ui)) "cell-input"))))))))

(deftest a-note-without-text
  (let [{:keys [doc]} (parse/parse-document "\\igt\n\\text a\n\\note {a}\n")
        note-text #(text (select (render/igt-body % (first (:igts doc)) {}) "note-text"))]
    (is (= "No text for this note" (note-text (editing doc))))
    (is (= "" (note-text (reading doc))))))

(deftest end-notes
  (let [latin (parsed fx/latin)]
    (testing "below the text: all the notes, in order"
      (let [h (render/end-notes (reading latin {:notes :end}))]
        (is (= ["1." "2." "3." "4." "5."] (map text (select h "note-n"))))
        (is (empty? (select (body latin 0 {:notes :end}) #(= :ol.notes (first %)))))))
    (testing "otherwise only those shown under no IGT"
      (is (nil? (render/end-notes (reading latin))))
      (let [doc (parsed "\\igt\n\\text a\n\\end\n\\note[later] On the whole text.\n")]
        (is (= ["1.On the whole text."] (map text (select (render/end-notes (reading doc)) #(= :li (first %))))))))
    (is (nil? (render/end-notes (reading latin {:notes :none}))))))

;; ---------------------------------------------------------------------------
;; Editing

(deftest cells-are-edited-in-place
  (let [doc (parsed fx/latin)
        igt (first (:igts doc))
        target {:igt (:id igt) :row "glmorph" :word 0}]
    (testing "each cell starts its own edit"
      (let [[cell] (rows (render/igt-body (editing doc) igt {}) "glmorph")]
        (is (contains? (classes cell) "editable"))
        (is (= "Click to edit the morphemic gloss" (:title (attrs cell))))
        (is (= [:edit/start target] (get-in (attrs cell) [:on :click])))))
    (testing "not when reading"
      (is (not-any? #(contains? (classes %) "editable") (select (body doc 0) "row"))))
    (testing "the cell being edited is an input, committed on blur"
      (let [h (render/igt-body (editing doc {:editing target :draft "sailor-NOM.SG"}) igt {})
            [input] (select h "cell-input")]
        (is (= "sailor-NOM.SG" (:value (attrs input))))
        (is (= [:edit/blur target] (get-in (attrs input) [:on :blur])))
        (is (= 1 (count (select h "cell-input"))))))))

(deftest empty-cells-keep-their-row
  (is (= render/nbsp (nth (row-cells (body (parsed fx/hebrew) 1) "glword") 2))))

(deftest a-free-translation-to-add
  (let [doc (parsed "\\igt\n\\text a\n")
        igt (first (:igts doc))
        free #(select (render/igt-body % igt {}) "free")]
    (is (empty? (free (reading doc))))
    (is (= ["+ free translation"] (map text (free (editing doc)))))
    (is (= [:edit/start {:igt (:id igt) :row "ft"}] (get-in (attrs (first (free (editing doc)))) [:on :click])))
    (is (seq (select (free (editing doc {:editing {:igt (:id igt) :row "ft"} :draft ""})) "cell-input")))))

(deftest links
  (let [doc (parsed fx/latin)
        url "https://en.wiktionary.org/wiki/vinco#Latin"
        link (fn [ctx] (first (select (render/igt-body ctx (get-in doc [:igts 4]) {}) "link")))]
    (testing "opens when reading"
      (let [a (link (reading doc))]
        (is (= ["a" url "_blank" "vi<n>c-unt"] [(tag a) (:href (attrs a)) (:target (attrs a)) (text a)]))))
    (testing "only shown where it goes when editing"
      (is (= [:span.link url] [(first (link (editing doc))) (:title (attrs (link (editing doc))))])))))

;; ---------------------------------------------------------------------------
;; The page around the IGTs

(deftest igts-under-their-sections
  (let [h (render/igts-view (reading (parsed fx/hebrew)))]
    (is (= ["At home" "At school"] (map text (select h "section-heading"))))
    (is (= ["1" "2" "3"] (map text (select h "label")))))
  (is (= [:h2.section-heading "s1"] (render/section-heading {:title "" :label "s1"}))))

(deftest the-legend
  (let [doc (parsed fx/latin)
        items (select (render/legend (reading doc)) "legend-item")]
    (is (= ["Nom" "Dat" "Acc" "Abl"] (map text items)))
    (is (= ["nominative" {:color "#929084"}] ((juxt :title :style) (attrs (first items)))))
    (is (nil? (render/legend (reading doc {:color false}))))
    (is (nil? (render/legend (reading (parsed fx/hebrew)))))
    (testing "a rule without a label is shown by its abbreviation"
      (is (= ["NOM"] (map text (select (render/legend (reading (parsed "\\color NOM #929084\n\\igt\n\\text a\n")))
                                       "legend-item")))))))

(deftest diagnostics
  (let [diags [{:level :error :msg "Bad." :source-line 3} {:level :warning :msg "Odd."}]]
    (is (nil? (render/diagnostics-view [])))
    (is (= [["error"] ["warning"]] (map #(vec (classes %)) (select (render/diagnostics-view diags) #(= :li (first %))))))
    (is (= ["ErrorBad." "WarningOdd."] (map text (select (render/diagnostics-view diags) #(= :li (first %))))))
    (testing "in a source editor, a problem links to its line"
      (let [[button] (select (render/diagnostics-view diags :goto? true) "line-link")]
        (is (= "Line 3" (text button)))
        (is (= [:source/goto 3] (get-in (attrs button) [:on :click])))))))

(deftest prose-and-formatting
  (is (= [[:a.link {:href "https://a.example" :target "_blank" :rel "noopener noreferrer"} "here"]]
         (select (render/prose "See [here](https://a.example).") "link")))
  (is (= ["fmt-italic"] (mapcat classes (filter element? (render/prose "an *aside*")))))
  (is (= ["ab" [:span {:class ["fmt-bold"]} "cd"] "e"]
         (map #(if (element? %) (update % 1 update :class vec) %)
              (render/formatted "abcde" [{:start 2 :end 4 :styles #{:bold}}])))))
