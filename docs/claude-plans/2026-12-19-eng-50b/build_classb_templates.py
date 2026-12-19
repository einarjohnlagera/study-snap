"""Builds the class-B scorer templates P and S from the shared body. Run: python3 -I build_classb_templates.py"""
import hashlib, pathlib
here = pathlib.Path(__file__).resolve().parent
out_dir = here.parents[2] / "backend" / "src" / "test" / "resources" / "benchmark"  # the instrument home (ENG-50b-4, in principle)
out_dir.mkdir(parents=True, exist_ok=True)
body = (here / "classb-scorer-template-body.txt").read_text(encoding="utf-8")
assert body.count("{{PACKET_JSONL}}") == 1 and "{{" not in body.replace("{{PACKET_JSONL}}", "")
for role in ("P", "S"):
    text = body.replace("@@ROLE@@", role)
    assert "@@" not in text
    out = out_dir / f"classb-scorer-template-{role}.txt"
    out.write_text(text, encoding="utf-8", newline="\n")
    digest = hashlib.sha256(out.read_bytes()).hexdigest()
    (out_dir / f"classb-scorer-template-{role}.txt.sha256").write_text(digest + "\n", encoding="utf-8")
    print(role, digest)
