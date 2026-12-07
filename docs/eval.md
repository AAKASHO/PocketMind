# Answer quality check (plan T18)

Manual, not a public accuracy claim. 20 questions over 3 public-domain PDFs, run on both phones.

## Method
- Documents: 3 public-domain PDFs (for example a product manual released by a government body, a
  Project Gutenberg book exported to PDF, and a lecture handout with an open licence). Record title, source URL and licence.
- 20 questions: 14 answerable from the documents (note the page), 3 answerable only by combining two passages, 3 not in the documents (expect "I couldn't find this in your documents.").
- For each answer record: correct / partly / wrong / correctly refused / wrongly refused, and whether the cited sources contain the answer.
- Tune chunk size, top-k and the similarity threshold (start 0.35) only from these results, and note each change in BUILD-NOTES.

## Results
Not run yet (needs the phone with a downloaded model).
