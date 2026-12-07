(ns gloss.markdown-test
  (:require [cljs.test :refer [deftest is testing]]
            [gloss.app.markdown :as md]
            [gloss.app.markdown-pages :as md-pages]
            [gloss.app.state :as state]
            [gloss.check :as check]
            [gloss.model :as model]
            [gloss.parse :as parse]))

(deftest markdown
  (is (= [{:type :heading :level 2 :text "Hi"}
          {:type :para :text "one two"}
          {:type :list :items ["a" "b c"]}
          {:type :fence :info "gloss" :text "\\tx a"}]
         (md/blocks "## Hi\n\none\ntwo\n\n- a\n- b\n  c\n\n```gloss\n\\tx a\n```")))
  (is (= ["a " [:code "x"] " " [:em "y"] " " [:strong "z"] " " [:a {:href "#q"} "l"] ""]
         (md/inline "a `x` *y* **z** [l](#q)")))
  (testing "a heading is drawn at its own level"
    (is (= [[:h2 ["A"]] [:h3 ["B"]]] (md/render "## A\n\n### B" nil))))
  (testing "a fence's line can end with a caption"
    (is (= [{:type :fence :info "gloss broken" :caption "Latin (Lehmann 1982: 211)." :text "\\tx a"}]
           (md/blocks "```gloss broken \"Latin (Lehmann 1982: 211).\"\n\\tx a\n```")))
    (is (= [{:source "\\tx a" :broken? false}]
           (md/examples {:body "```gloss \"not broken\"\n\\tx a\n```"}))))
  (testing "a link out of the site opens in a new tab"
    (is (= ["" [:a {:href "https://example.org" :target "_blank" :rel "noopener"} "x"] ""]
           (md/inline "[x](https://example.org)")))))

(deftest drawing-a-page
  (testing "paragraphs and lists"
    (is (= [[:p ["one " [:em "two"] ""]] [:ul [[:li ["a"]] [:li ["b"]]]]]
           (md/render "one *two*\n\n- a\n- b" nil))))
  (testing "each code block is given its place among the page's code blocks, not among all its blocks"
    (let [page "## A\n\nText.\n\n```gloss\none\n```\n\n- item\n\n```\ntwo\n```\n\nMore.\n\n```gloss broken\nthree\n```"
          seen (atom [])]
      (doall (md/render page (fn [b n] (swap! seen conj [n (:text b)]) [:fence n])))
      (is (= [[0 "one"] [1 "two"] [2 "three"]] @seen))
      (is (= [[:fence 0] [:fence 1] [:fence 2]] (filter #(= :fence (first %)) (md/render page (fn [_ n] [:fence n]))))))))

(deftest where-blocks-end
  (testing "a list right after a paragraph line, and a paragraph line right after a list"
    (is (= [{:type :para :text "Some:"} {:type :list :items ["a" "b"]} {:type :para :text "Then more."}]
           (md/blocks "Some:\n- a\n- b\nThen more."))))
  (testing "a # heading, a code block left open, Windows line ends"
    (is (= [{:type :heading :level 1 :text "T"}] (md/blocks "# T")))
    (is (= [{:type :fence :info "" :text "a\nb"}] (md/blocks "```\na\nb")))
    (is (= [{:type :para :text "a b"} {:type :para :text "c"}] (md/blocks "a\r\nb\r\n\r\nc")))))

(deftest which-code-blocks-are-examples
  (is (= [{:source "a" :broken? false} {:source "b" :broken? true} {:source "c" :broken? false}]
         (md/examples {:body "```gloss\na\n```\n```gloss broken\nb\n```\n```gloss grid\nc\n```\n```\nd\n```\n```text\ne\n```"}))))

(deftest text-that-only-looks-like-a-mark
  (doseq [t ["2 * 3" "a ` b" "**x" "[no link]" "[x] (y)"]]
    (is (= [t] (md/inline t)) t)))

(deftest reading-a-page
  (is (= {:front-matter {:description "D"} :title "T" :body "\nB"}
         (md/read-page "---\ndescription: D\n---\n\n# T\n\nB")))
  (is (nil? (:title (md/read-page "## Not a title\n\nB"))))
  (testing "without front matter; a front matter line that isn't key: value is skipped"
    (is (= {:front-matter {} :title "T" :body "B"} (md/read-page "# T\nB")))
    (is (= {:description "D"} (:front-matter (md/read-page "---\nnot a field\ndescription: D\n---\n# T"))))))

;; The rest checks every Markdown page: the Guide's, and About.

(deftest titles
  ;; One # heading: the page's title, first.
  (doseq [{:keys [address title body]} md-pages/pages]
    (is (seq title) address)
    (is (not-any? #(and (= :heading (:type %)) (= 1 (:level %))) (md/blocks body)) address)))

(deftest descriptions
  ;; What a page says it is about (the Guide's index shows it): short, and
  ;; in plain words (no commands or code).
  (doseq [{:keys [address description body]} md-pages/pages]
    (is (seq description) address)
    (is (<= (count description) 100) address)
    (is (not (re-find #"[\\`]" (str description))) address)
    (is (not (re-find #"(?m)^description:" body)) address)))

(deftest links-lead-to-pages
  ;; An address the site doesn't know is taken for one of the reader's own
  ;; texts (:own), so a link to one leads nowhere.
  (doseq [{:keys [address body]} md-pages/pages
          [_ target] (re-seq #"\]\(#([^)]*)\)" body)]
    (is (not= :own (:page (state/route-of (str "#" target))))
        (str address " links to #" target))))

(deftest examples-parse-cleanly
  ;; In the version the site writes, so an example written with version 1's
  ;; commands is flagged.
  (doseq [p md-pages/pages
          {:keys [source broken?]} (md/examples p)]
    (let [{:keys [doc] :as parsed} (parse/parse-document source model/format-version)
          problems (check/problems parsed)]
      (testing (str (:address p) ":\n" source)
        (is (seq (:igts doc)))
        (if broken?
          (is (seq problems))
          (is (empty? problems)))))))
