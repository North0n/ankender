"""Migrate a closed Ankender collection into a NEW directory using desktop Anki's Python.

Usage: python tools/migrate_pronunciations.py path/to/collection.anki2 output_dir
Only the database is copied. Leave media in the original profile. Never open the
original through Anki here. Review the copy before installing it or doing a full sync.
"""
import argparse
from collections import defaultdict
from html import escape, unescape
from pathlib import Path
import re
import shutil

from anki.collection import Collection


ANSWER = (Path(__file__).resolve().parents[1] / "app/src/main/assets/reverse_answer.html").read_text().strip()
LINKED = ["Expression", "Translation", "UsageSituation", "UsagePrompt", "UsageAnswer"]
BASIC = ["Front", "Back"]
TERM = re.compile(r'<span class="ak-term" data-ipa="([^"<>]+)">([^<>]+)</span>')
SEPARATOR = re.compile(r'<span class="ak-sep">(?:, |<br>)</span>')


def require(condition, error):
    if not condition:
        raise ValueError(error)


def unpack(field):
    """Accept only the previous renderer's output. Never discard unknown markup."""
    words, readings = [], []
    for part in SEPARATOR.split(field):
        match = TERM.fullmatch(part)
        require(match, "Unexpected markup in the English list")
        ipa, term = (unescape(value).strip() for value in match.groups())
        require(term and ipa and not re.search(r"[\[\]\r\n]", ipa), "Invalid IPA row")
        words.append(escape(term, quote=False))
        readings.append(escape(f"{term} [{ipa}]", quote=False))
    require(len({w.lower() for w in words}) == len(words), "Ambiguous pronunciation keys")
    return ", ".join(words), "<br>".join(readings)


def pronunciation_field(models):
    return dict(models.new_field("Pronunciations"), collapsed=True, excludeFromSearch=True)


def vocabulary_model(models, english_first):
    # Some Basic notes have the opposite order. Keeping their original template
    # ordinals also keeps each existing card ID attached to its original question.
    order = "English" if english_first else "Russian"
    name = f"Ankender Vocabulary ({order} first)"
    require(not models.by_name(name), f"Destination already exists: {name}")
    model = models.new(name)
    model["flds"] = [
        models.new_field("Expression"), models.new_field("Translation"),
        dict(models.new_field("Add Reverse"), collapsed=True), pronunciation_field(models),
    ]
    templates = [
        ("Reverse", "{{Translation}}", ANSWER),
        ("Forward", "{{Expression}}", "{{FrontSide}}<hr>{{Translation}}"),
    ]
    if english_first:
        templates.reverse()
    for i, (name, question, answer) in enumerate(templates):
        if i:
            question = "{{#Add Reverse}}" + question + "{{/Add Reverse}}"
        model["tmpls"].append(dict(models.new_template(name), qfmt=question, afmt=answer))
    return models.add_dict(model).id


def migrate(col):
    models = col.models
    current_model = col.get_config("curModel")
    did = col.decks.id_for_name("My Words")
    require(did, "My Words not found")
    cards = col.db.all("select * from cards order by id")
    reviews = col.db.all("select * from revlog order by id")
    other = {}
    expected = {}
    linked = set()
    groups = defaultdict(list)
    ids = set(col.db.list("select nid from cards where did=? or odid=?", did, did))
    require(ids and not col.db.scalar(
        "select 1 from cards where did!=? and odid!=? and nid in "
        "(select nid from cards where did=? or odid=?)", did, did, did, did
    ), "A vocabulary note spans multiple decks")
    for nid, mid, raw, guid, tags in col.db.all("select id,mid,flds,guid,tags from notes"):
        if nid not in ids:
            other[nid] = (mid, raw, guid, tags)
            continue
        fields = raw.split("\x1f")
        model = models.get(mid)
        names = [f["name"] for f in model["flds"]]
        if "Pronunciations" in names and "ak-term" not in raw:
            other[nid] = (mid, raw, guid, tags)
            continue
        if names == LINKED:
            require(model["name"].startswith("Ankender") and
                    [t["name"] for t in model["tmpls"]] == ["Reverse", "Forward", "Usage"] and
                    "data-ipa" in model["tmpls"][0]["afmt"], "Unexpected Ankender model")
            english, ipa = unpack(fields[0])
            linked.add(mid)
            target = [english, *fields[1:], ipa]
        else:
            require(names in (BASIC, BASIC + ["Add Reverse"]) and
                    len(model["tmpls"]) == len(names) - 1 and model["name"].startswith("Basic"),
                    f"Unknown vocabulary model on note {nid}")
            marked = [i for i in (0, 1) if "ak-term" in fields[i]]
            if marked:
                require(len(marked) == 1, f"Ambiguous English side on note {nid}")
                index = marked[0]
                english, ipa = unpack(fields[index])
            else:
                # Standalone English -> Russian notes never had an IPA answer.
                require(names == BASIC and re.search("[a-zA-Z]", fields[0]) and
                        re.search("[а-яА-ЯёЁ]", fields[1]), f"Cannot determine direction on note {nid}")
                index, english, ipa = 0, fields[0], ""
            groups[mid, index].append(nid)
            target = [english, fields[1-index], fields[2] if len(fields) == 3 else "", ipa]
        expected[nid] = (target, guid, tags)

    for mid in linked:
        require(set(col.db.list("select id from notes where mid=?", mid)) <= expected.keys(),
                "Ankender model is shared outside My Words")
        model = models.get(mid)
        model["flds"].append(pronunciation_field(models))
        model["tmpls"][0]["afmt"] = ANSWER
        models.update_dict(model)

    targets = {i: vocabulary_model(models, i == 0) for i in {i for _, i in groups}}
    # Adding a note type also changes Anki's default for subsequent manual notes.
    if current_model is not None and col.get_config("curModel") != current_model:
        col.set_config("curModel", current_model)
    for (mid, index), nids in groups.items():
        model = models.get(mid)
        request = models.change_notetype_info(old_notetype_id=mid, new_notetype_id=targets[index]).input
        request.new_fields[:] = [index, 1-index, 2 if len(model["flds"]) == 3 else -1, -1]
        request.new_templates[:] = [0, 1 if len(model["tmpls"]) == 2 else -1]
        request.note_ids.extend(nids)
        models.change_notetype_of_notes(request)

    notes = []
    for nid, (fields, _, _) in expected.items():
        note = col.get_note(nid)
        note.fields[:] = fields
        notes.append(note)
    if notes:
        col.update_notes(notes)

    require(cards == col.db.all("select * from cards order by id"), "Card or schedule changed")
    require(reviews == col.db.all("select * from revlog order by id"), "Review history changed")
    require(len(other) + len(expected) == col.db.scalar("select count(*) from notes"), "Note count changed")
    for nid, mid, raw, guid, tags in col.db.all("select id,mid,flds,guid,tags from notes"):
        if nid in expected:
            require((raw.split("\x1f"), guid, tags) == expected[nid], f"Unexpected fields on {nid}")
        else:
            require((mid, raw, guid, tags) == other[nid], f"Unrelated note changed on {nid}")
    require(col.db.scalar("pragma integrity_check") == "ok", "Database integrity check failed")
    print(f"Converted {len(notes)} notes. Verified {len(cards)} cards and {len(reviews)} reviews.")


def source_state(path):
    require(not any(Path(str(path) + s).exists() for s in ("-wal", "-shm", "-journal")),
            "Close Anki before copying the collection")
    stat = path.stat()
    return stat.st_ino, stat.st_size, stat.st_mtime_ns


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output_dir", type=Path)
    args = parser.parse_args()
    source = args.source.resolve(strict=True)
    before = source_state(source)
    args.output_dir.mkdir(mode=0o700)
    dest = args.output_dir / "collection.anki2"
    shutil.copyfile(source, dest)
    require(source_state(source) == before, "Source changed during the copy")
    col = Collection(str(dest.resolve()))
    try:
        migrate(col)
    finally:
        col.close()


if __name__ == "__main__":
    main()
