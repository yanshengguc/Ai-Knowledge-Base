#!/usr/bin/env python3
"""Bounded public-fixture evaluation. Credentials remain in process memory; no automatic retries."""
import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import json
import os
from pathlib import Path
import re
import urllib.request
import urllib.error
import textwrap

ROOT = Path(__file__).resolve().parents[1]

def strict_json_loads(text):
    def unique_object(pairs):
        result = {}
        for key, value in pairs:
            if key in result: raise ValueError("Duplicate JSON key rejected")
            result[key] = value
        return result
    return json.loads(text, object_pairs_hook=unique_object)

def validate_public_inputs(inputs):
    """Require exactly the source, answer and prompt exported from current public fixtures."""
    fixtures = json.loads((ROOT / "scripts/fixtures/learning-feedback-cases.json").read_text(encoding="utf-8"))["cases"]
    chapters = json.loads((ROOT / "scripts/fixtures/learning-quality.json").read_text(encoding="utf-8"))["chapters"]
    template = (ROOT / "src/main/resources/prompts/learning-feedback-v2.txt").read_text(encoding="utf-8")
    prefix = template.split("{{INPUT_JSON}}")[0]
    references = {case["id"]: case for case in fixtures}
    seen = set()
    for case in inputs["cases"]:
        if case.get("id") not in references or case["id"] in seen: raise ValueError("Unknown or duplicate public case")
        seen.add(case["id"])
        prompt = case.get("prompt", "")
        if not prompt.startswith(prefix): raise ValueError("Prompt does not match the production template")
        sample = references[case["id"]]
        materials = [chapter for chapter in chapters if chapter["id"].startswith(sample["id"].split("-")[0])]
        source_numbers = {chapter["id"]: index + 1 for index, chapter in enumerate(materials)}
        expected = {"question": sample["question"], "learnerAnswer": sample["learnerAnswer"],
                    "materials": [{"label": index + 1, "text": chapter["source"]} for index, chapter in enumerate(materials)],
                    "fixedCriteria": [{"criterionIndex": index + 1, "point": point["point"],
                                       "source": source_numbers[point["sourceId"]], "quote": point["quote"]}
                                      for index, point in enumerate(sample["fixedCriteria"])]}
        if strict_json_loads(prompt[len(prefix):]) != expected: raise ValueError("Non-public or altered evaluation data rejected")

def settings():
    wanted = {"spring.ai.openai.base-url", "spring.ai.openai.api-key", "spring.ai.openai.chat.options.model"}
    values = {}
    for name in ("application.properties", "application-local.properties"):
        for line in (ROOT / "src/main/resources" / name).read_text(encoding="utf-8").splitlines():
            if "=" in line and not line.lstrip().startswith("#"):
                key, value = line.split("=", 1)
                if key.strip() in wanted:
                    value = value.strip()
                    match = re.fullmatch(r"\$\{([A-Z0-9_]+)(?::(.*))?\}", value)
                    values[key.strip()] = os.getenv(match[1], match[2] or "") if match else value
    if not values.get("spring.ai.openai.api-key"): raise ValueError("Configured API key is unavailable")
    if not values.get("spring.ai.openai.base-url", "").startswith("https://"): raise ValueError("Evaluation requires configured HTTPS provider")
    return values

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--inputs", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--live", action="store_true", help="Explicitly run up to 20 public case requests")
    args = parser.parse_args()
    inputs = strict_json_loads(args.inputs.read_text(encoding="utf-8"))
    if len(inputs["cases"]) > 20 or not inputs["cases"]: raise ValueError("Expected 1..20 bounded public inputs")
    validate_public_inputs(inputs)
    if not args.live:
        print(f"Dry run: {len(inputs['cases'])} cases, no credentials read and no network calls")
        return
    if args.output.exists(): raise ValueError("Output already exists; do not silently repeat paid or uncertain calls")
    config = settings()
    endpoint = config["spring.ai.openai.base-url"].rstrip("/") + "/v1/chat/completions"
    model = config["spring.ai.openai.chat.options.model"]
    generation_source = (ROOT / "src/main/java/com/yansheng/aiknowledgebase/service/impl/GenerationServiceImpl.java").read_text(encoding="utf-8")
    system = textwrap.dedent(re.search(r'SYSTEM_PROMPT\s*=\s*"""\n(.*?)"""', generation_source, re.S)[1])
    results = {"promptVersion": inputs["promptVersion"], "model": model, "cases": []}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    def run(case):
        payload = {"model": model, "messages": [{"role": "system", "content": system},
                                              {"role": "user", "content": case["prompt"]}],
                   "stream": False}
        request = urllib.request.Request(endpoint, json.dumps(payload, ensure_ascii=False).encode(),
            {"Authorization": "Bearer " + config["spring.ai.openai.api-key"], "Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(request, timeout=90) as response:
                result = json.load(response)
            return {"id": case["id"], "output": result["choices"][0]["message"]["content"], "usage": result.get("usage", {})}
        except urllib.error.HTTPError as error:
            return {"id": case["id"], "output": "", "transportError": "HTTP " + str(error.code)}
        except Exception as error:
            return {"id": case["id"], "output": "", "transportError": type(error).__name__}
    with ThreadPoolExecutor(max_workers=2) as pool:
        for future in as_completed([pool.submit(run, case) for case in inputs["cases"]]):
            result = future.result()
            results["cases"].append(result)
            args.output.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
            print(f"Saved {len(results['cases'])}/{len(inputs['cases'])}: {result['id']}", flush=True)
    print("Requests complete. Run Java production validator and manually review each result; no automatic approval.")

if __name__ == "__main__":
    main()
