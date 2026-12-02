from pathlib import Path


FILES = [
    Path(r"app/src/main/java/com/example/gymtracker/MainActivity.kt"),
    Path(r"app/src/main/java/com/example/gymtracker/AdminUpdateTools.kt"),
]

REPLACEMENTS = [
    ("Ã‰", "É"),
    ("Ã©", "é"),
    ("Ã¨", "è"),
    ("Ãª", "ê"),
    ("Ã¢", "â"),
    ("Ã ", "à"),
    ("Ã¹", "ù"),
    ("Ã»", "û"),
    ("Ã§", "ç"),
    ("Ã®", "î"),
    ("Ã´", "ô"),
    ("Ã€", "À"),
    ("ÃŠ", "Ê"),
    ("ÃŽ", "Î"),
    ("Ã”", "Ô"),
    ("â€¢", "•"),
    ("âœ…", "✅"),
    ("âŒ", "❌"),
    ("â", "’"),
    ("â", "‘"),
    ("â", "–"),
    ("â€”", "—"),
]


def fix_text(text: str) -> str:
    for old, new in REPLACEMENTS:
        text = text.replace(old, new)
    return text


def main() -> None:
    for path in FILES:
        text = path.read_text(encoding="utf-8")
        fixed = fix_text(text)
        path.write_text(fixed, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
