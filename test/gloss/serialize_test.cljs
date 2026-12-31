(ns gloss.serialize-test
  (:require [cljs.test :refer [deftest is testing]]
            [clojure.string :as str]
            [gloss.edit :as edit]
            [gloss.model :as model]
            [gloss.parse :as parse]
            [gloss.serialize :as ser]))

(defn- parsed
  "The document `src` parses to, which must have no problems."
  [src]
  (let [{:keys [doc diagnostics]} (parse/parse-document src)]
    (assert (empty? diagnostics) (pr-str diagnostics))
    doc))

(defn- written
  "The source the site writes for `doc`, without its header."
  [doc]
  (second (str/split (ser/document-source doc) #"\n\n" 2)))

(defn- reads-back?
  "Whether `doc`, written out and read again, is the same document."
  [doc]
  (= (model/without-ids doc) (model/without-ids (parsed (ser/document-source doc)))))

(deftest doubled-delimiters-in-an-informal-gloss
  (let [doc (parsed "\\igt\n\\text a b c\n\\glword a\\=\\=b x\\~\\~y 1\\+\\+\n")]
    (is (= ["a==b" "x~~y" "1++"] (map (comp first model/glword) (get-in doc [:igts 0 :words]))))
    (is (str/includes? (written doc) "\\glword a\\=\\=b x\\~\\~y 1\\+\\+"))
    (is (reads-back? doc)))
  (testing "a single one is no delimiter, and is written as it is"
    (let [doc (parsed "\\igt\n\\text a\n\\glword a=b~c+d\n")]
      (is (str/includes? (written doc) "\\glword a=b~c+d"))
      (is (reads-back? doc)))))

(deftest words-without-a-morph-entry
  (let [{:keys [doc diagnostics]} (parse/parse-document "\\igt\n\\text puer-ōs, well-known!\n  \\morph puer-ōs\n")
        src (ser/document-source doc)]
    (is (= ["The \\morph tier has 1 entry for 2 words; the last word is left without one."] (map :msg diagnostics)))
    (testing "is written with the word's letters as its entry, without its punctuation"
      (is (str/includes? (written doc) "\\morph puer-ōs wellknown\n"))
      (is (= [["puer" "ōs"] ["well-known"]] (map #(map :text (model/segs % "text")) (get-in (parsed src) [:igts 0 :words])))
          "so a hyphen in the word isn't read as a morpheme break")
      (is (empty? (:diagnostics (parse/parse-document src))) "which reads without the warning")
      (is (= src (ser/document-source (parsed src))) "and is written the same from then on"))))

(deftest elision-inside-a-word
  (let [doc (parsed "\\igt\n\\scan _ u\n\\text puerum\n  \\syl pu(e)-rum\n")]
    (is (str/includes? (written doc) "\\syl pu(e)-rum"))
    (is (reads-back? doc)))
  (testing "and across a word boundary"
    (let [doc (parsed "\\igt\n\\scan _ u _\n\\text ille ubi\n  \\syl il-l(e)‿u-bi\n")]
      (is (str/includes? (written doc) "\\syl il-l(e)‿u-bi"))
      (is (reads-back? doc)))))

(deftest anceps
  (let [doc (parsed "\\igt\n\\scan x _\n\\text puer\n  \\syl pu-er\n")]
    (is (str/includes? (written doc) "\\scan x _"))
    (is (reads-back? doc))))

(deftest scansion-that-cant-be-placed-is-kept
  (let [{:keys [doc diagnostics]} (parse/parse-document "\\igt\n\\scan _ u u\n\\text lūna\n  \\syl lū-na\n")
        src (ser/document-source doc)]
    (is (seq diagnostics))
    (is (str/includes? src "\\scan _ u u\n") "as written")
    (is (str/includes? src "\\syl lū-na\n"))
    (is (= (model/without-ids doc) (model/without-ids (:doc (parse/parse-document src)))))))

(deftest a-section-without-igts-keeps-its-place
  (let [doc (parsed "\\section[a] One\n\\igt\n\\text a\n\\section[b] Two\n\\section[c] Three\n\\igt\n\\text c\n\\section[d] Four\n")
        src (written doc)]
    (is (= ["\\section[a] One" "\\section[b] Two" "\\section[c] Three" "\\section[d] Four"]
           (filter #(str/starts-with? % "\\section") (str/split-lines src))))
    (is (str/includes? src "\\section[b] Two\n\n\\section[c] Three\n\n\\igt"))
    (is (reads-back? doc))))

(deftest header
  (let [doc (parsed (str "\\title T\n\\about One\nTwo\n\\dir rtl\n\\lang he\n"
                         "\\abbr ZZ last\n\\abbr AA first\n\\igt\n\\text a\n"))
        header (first (str/split (ser/document-source doc) #"\n\n"))]
    (is (= (str "\\glosshubformat 2\n\\title T\n\\about One\n    Two\n\\dir rtl\n\\lang he\n"
                "\\abbr AA first\n\\abbr ZZ last")
           header)
        "abbreviations in order, so a text is always written the same way")
    (is (reads-back? doc))))

(deftest header-set-by-an-edit
  ;; As the title's cell and "Save as the text's order" set them.
  (let [doc (-> (parsed "\\title T\n\\igt\n\\text a\n\\glmorph x\n")
                (edit/set-meta :title "U")
                (edit/set-meta :order ["glmorph" "text"]))]
    (is (= "U" (model/meta-of doc :title)))
    (is (= "\\glosshubformat 2\n\\title U\n\\order glmorph text"
           (first (str/split (ser/document-source doc) #"\n\n"))))
    (is (reads-back? doc))))

(deftest prose-keeps-its-lines
  (let [doc (parsed "\\igt\n\\text a\n\\ft One\nTwo\n\\note {a} Three\nFour\n")]
    (is (str/includes? (written doc) "\\ft One\n    Two\n"))
    (is (str/includes? (written doc) "\\note {a} Three\n    Four"))
    (is (reads-back? doc))))

(deftest reserved-characters-in-a-reading
  (let [doc (parsed "\\igt\n\\text {學|a\\|b\\}c}\n")]
    (is (= "a|b}c" (:text (first (model/word-ruby (get-in doc [:igts 0 :words 0]))))))
    (is (str/includes? (written doc) "\\text {學|a\\|b\\}c}"))
    (is (reads-back? doc))))
