#!/usr/bin/env python3
"""Copy local backend settings into Android's local.properties."""

import argparse
from pathlib import Path
import re
import sys


PROJECT_DIR = Path(__file__).resolve().parent.parent


def parse_env_value(value: str, line_number: int) -> str:
    value = value.strip()
    if not value or value[0] not in "\"'":
        return re.split(r"\s+#", value, maxsplit=1)[0].rstrip()

    quote = value[0]
    result = []
    index = 1
    escapes = {"n": "\n", "r": "\r", "t": "\t", '"': '"', "\\": "\\"}
    while index < len(value):
        character = value[index]
        if character == quote:
            remainder = value[index + 1:].strip()
            if remainder and not remainder.startswith("#"):
                raise ValueError(f"Unexpected text after quoted value on .env line {line_number}")
            return "".join(result)
        if quote == '"' and character == "\\" and index + 1 < len(value):
            index += 1
            escaped = value[index]
            result.append(escapes.get(escaped, "\\" + escaped))
        else:
            result.append(character)
        index += 1
    raise ValueError(f"Unterminated quoted value on .env line {line_number}")


def read_backend_env(path: Path) -> dict[str, str]:
    settings = {}
    for line_number, line in enumerate(path.read_text(encoding="utf-8-sig").splitlines(), 1):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("export "):
            line = line[7:].lstrip()
        name, separator, value = line.partition("=")
        name = name.strip()
        if not separator or not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", name):
            raise ValueError(f"Invalid assignment on .env line {line_number}")
        settings[name] = parse_env_value(value, line_number)
    for required in ("SUPABASE_ANON_KEY", "test_key"):
        if not settings.get(required, "").strip():
            raise ValueError(f"Missing nonempty {required} in {path}")
    return settings


def escape_property_value(value: str) -> str:
    escaped = []
    special = {"\\": "\\\\", "\t": "\\t", "\n": "\\n", "\r": "\\r", "\f": "\\f"}
    for index, character in enumerate(value):
        if character in special:
            escaped.append(special[character])
        elif character in "=:#!" or (index == 0 and character == " "):
            escaped.append("\\" + character)
        elif ord(character) < 32 or ord(character) > 126:
            encoded = character.encode("utf-16-be")
            escaped.extend(
                f"\\u{int.from_bytes(encoded[offset:offset + 2], 'big'):04x}"
                for offset in range(0, len(encoded), 2)
            )
        else:
            escaped.append(character)
    return "".join(escaped)


def property_name(line: str) -> str | None:
    line = line.lstrip(" \t\f")
    if not line or line[0] in "#!":
        return None
    name = []
    index = 0
    escapes = {"t": "\t", "n": "\n", "r": "\r", "f": "\f"}
    while index < len(line):
        character = line[index]
        if character in "=: \t\f":
            break
        if character == "\\" and index + 1 < len(line):
            index += 1
            character = line[index]
            if character == "u" and index + 4 < len(line):
                try:
                    character = chr(int(line[index + 1:index + 5], 16))
                except ValueError:
                    return None
                index += 4
            else:
                character = escapes.get(character, character)
        name.append(character)
        index += 1
    return "".join(name)


def property_blocks(content: str):
    lines = content.splitlines(keepends=True)
    index = 0
    while index < len(lines):
        physical = [lines[index]]
        logical = lines[index].rstrip("\r\n")
        index += 1
        is_comment = logical.lstrip(" \t\f").startswith(("#", "!"))
        while not is_comment and index < len(lines):
            trailing_slashes = len(logical) - len(logical.rstrip("\\"))
            if trailing_slashes % 2 == 0:
                break
            physical.append(lines[index])
            logical = logical[:-1] + lines[index].rstrip("\r\n").lstrip(" \t\f")
            index += 1
        yield "".join(physical), property_name(logical)


def update_local_properties(path: Path, settings: dict[str, str]) -> None:
    content = path.read_bytes().decode("utf-8-sig") if path.exists() else ""
    newline = "\r\n" if "\r\n" in content else "\n"
    output = []
    written = set()
    for original, name in property_blocks(content):
        if name not in settings:
            output.append(original)
        elif name not in written:
            ending = "\r\n" if original.endswith("\r\n") else "\n" if original.endswith("\n") else ""
            output.append(f"{name}={escape_property_value(settings[name])}{ending}")
            written.add(name)

    result = "".join(output)
    for name, value in settings.items():
        if name not in written:
            if result and not result.endswith(("\r", "\n")):
                result += newline
            result += f"{name}={escape_property_value(value)}{newline}"
    path.write_bytes(result.encode("utf-8"))


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Copy backend .env settings into Android local.properties."
    )

    parser.add_argument(
        "backend_env",
        type=Path,
        help="Path to the backend .env file"
    )

    parser.add_argument(
        "local_properties",
        type=Path,
        help="Path to Android local.properties"
    )

    parser.add_argument(
        "--host",
        default="10.0.2.2",
        help="Backend host as seen by Android (default: %(default)s)"
    )

    args = parser.parse_args()

    host = args.host.strip()

    if not host or not re.fullmatch(r"[A-Za-z0-9._-]+", host):
        parser.error(
            "--host must contain a hostname or IPv4 address "
            "without a scheme or port"
        )

    try:
        backend = read_backend_env(args.backend_env)

        supabase_url = f"http://{host}:54321"
        powersync_url = f"http://{host}:8080"

        settings = {
            "SUPABASE_URL": supabase_url,
            "SUPABASE_ANON_KEY": backend["SUPABASE_ANON_KEY"],
            "POWERSYNC_URL": powersync_url,
            "TEST_SUPABASE_URL": supabase_url,
            "TEST_SUPABASE_ANON_KEY": backend["SUPABASE_ANON_KEY"],
            "TEST_POWERSYNC_URL": powersync_url,
            "TEST_KEY": backend["test_key"],
        }

        update_local_properties(
            args.local_properties,
            settings
        )

    except (OSError, UnicodeError, ValueError) as error:
        print(
            f"Configuration failed: {error}",
            file=sys.stderr
        )
        return 1

    print(
        f"Updated {args.local_properties}: "
        f"{', '.join(settings)}"
    )

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
