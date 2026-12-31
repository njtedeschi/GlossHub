(ns gloss.edit
  "Edits: pure functions from a document to a document, used by the
  website's editors (a cell, an IGT's source, a note's text). Each name
  forwards to the editors of the model that holds documents (see
  gloss.model)."
  (:require [gloss.old.edit :as impl]))

(def set-meta impl/set-meta)
(def update-igt impl/update-igt)
(def set-entry impl/set-entry)
(def set-free impl/set-free)
(def set-note impl/set-note)
(def replace-igt impl/replace-igt)
(def insert-igts impl/insert-igts)
(def replace-document impl/replace-document)
(def preview-replace impl/preview-replace)
(def preview-insert impl/preview-insert)
(def delete-igt impl/delete-igt)
