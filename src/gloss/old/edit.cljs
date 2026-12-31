(ns gloss.old.edit
  "Edits of the parsed document (through gloss.edit, which forwards here):
  pure functions from a document to a document, used by the
  website's editors (a cell, an IGT's source, a note's text)."
  (:require [clojure.string :as str]
            [gloss.chars :as chars]
            [gloss.old.model :as model]
            [gloss.morph :as morph]
            [gloss.notes :as notes]
            [gloss.parse :as parse]))

(defn set-meta
  "Sets `k` in the document's metadata to `v` (see gloss.model/meta-of)."
  [doc k v]
  (assoc doc k v))

(defn update-igt
  "The document with IGT `igt-id` replaced by (f igt & args)."
  [doc igt-id f & args]
  (if-let [i (model/igt-index doc igt-id)]
    (apply update-in doc [:igts i] f args)
    doc))

(defn- set-translit
  "A word with its transliteration (plain text) set, divided again by its
  \\morph[translit] entry."
  [word text]
  (let [core (chars/strip-punct (chars/hide-escapes text))
        result (morph/segment-word core (some-> (model/morph-src word "translit") chars/hide-escapes))]
    (update-in word [:surfaces "translit"] assoc
               :segs (chars/restore-escapes (:segs result))
               :morph-problems (morph/segment-problems result))))

(defn set-entry
  "Sets word `i`'s entry in tier `tier` (\\text[translit] or a
  gloss.tiers/word-entries tier) from the text typed for it."
  [doc igt-id i tier text]
  (update-igt doc igt-id update-in [:words i]
              (fn [word]
                (if (= tier "translit")
                  (set-translit word text)
                  (let [[fields] (parse/read-entry tier (chars/hide-escapes text))]
                    (parse/put-fields word (chars/restore-escapes fields)))))))

(defn set-free
  "Sets an IGT's free translation."
  [doc igt-id text]
  (update-igt doc igt-id assoc :free (str/trim text)))

(defn set-note
  "Sets the text of the note with key `k` (gloss.notes/note-key): those
  under IGTs are counted first, then those after \\end, as
  gloss.notes/all-notes counts them."
  [doc k text]
  (let [paths (concat (for [[i igt] (map-indexed vector (:igts doc))
                            j (range (count (:notes igt)))]
                        [:igts i :notes j])
                      (for [j (range (count (:notes doc)))] [:notes j]))
        path (first (keep-indexed (fn [i p] (when (= k (notes/note-key (get-in doc p) i)) p)) paths))]
    (if path
      (assoc-in doc (conj path :text) (str/trim text))
      doc)))

(defn- in-section
  "IGTs (just parsed) as IGTs of `section`, where they are put."
  [section new-igts]
  (map #(cond-> (dissoc % :section) section (assoc :section section)) new-igts))

(defn replace-igt
  "Replaces IGT `igt-id` with the IGTs of `fragment` (gloss.parse/
  parse-igts: a block can give several, each with the notes written under
  it)."
  [doc igt-id fragment]
  (let [i (model/igt-index doc igt-id)
        igts (:igts doc)]
    (assoc doc :igts (vec (concat (subvec igts 0 i)
                                  (in-section (get-in igts [i :section]) (:igts fragment))
                                  (subvec igts (inc i)))))))

(defn insert-igts
  "Inserts the IGTs of `fragment` (gloss.parse/parse-igts) after IGT
  `after-idx` (or at the end), in that IGT's section."
  [doc after-idx fragment]
  (let [igts (:igts doc)
        at (if after-idx (inc after-idx) (count igts))]
    (assoc doc :igts (vec (concat (subvec igts 0 at)
                                  (in-section (:section (get igts (dec at))) (:igts fragment))
                                  (subvec igts at))))))

(defn replace-document
  "The document as its source now reads (`new`, just parsed from the
  source of `doc`, edited)."
  [_doc new]
  new)

(defn preview-replace
  "`replace-igt` as an IGT's source editor previews it."
  [doc igt-id fragment]
  (replace-igt doc igt-id fragment))

(defn preview-insert
  "`insert-igts` as an IGT's source editor previews it."
  [doc after-idx fragment]
  (insert-igts doc after-idx fragment))

(defn delete-igt
  "Removes IGT `igt-id`."
  [doc igt-id]
  (update doc :igts (fn [ls] (vec (remove #(= igt-id (:id %)) ls)))))
