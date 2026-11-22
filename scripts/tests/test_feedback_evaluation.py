"""Evaluation input guards, no credentials or network calls."""
import importlib.util
import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("feedback_evaluation", ROOT / "scripts/evaluate-learning-feedback.py")
runner = importlib.util.module_from_spec(spec)
spec.loader.exec_module(runner)

class FeedbackEvaluationInputTests(unittest.TestCase):
    def test_arbitrary_private_prompt_and_unknown_id_are_rejected(self):
        with self.assertRaises(ValueError):
            runner.validate_public_inputs({"cases":[{"id":"private","prompt":"私密资料"}]})
    def public_case(self):
        samples = json.loads((ROOT / "scripts/fixtures/learning-feedback-cases.json").read_text(encoding="utf-8"))["cases"]
        chapters = json.loads((ROOT / "scripts/fixtures/learning-quality.json").read_text(encoding="utf-8"))["chapters"]
        sample = samples[0]
        prefix = (ROOT / "src/main/resources/prompts/learning-feedback-v2.txt").read_text(encoding="utf-8").split("{{INPUT_JSON}}")[0]
        data = {"question":sample["question"],"learnerAnswer":sample["learnerAnswer"],
                "materials":[{"label":1,"text":chapters[0]["source"]}],
                "fixedCriteria":[{"criterionIndex":1,"point":sample["fixedCriteria"][0]["point"],"source":1,"quote":sample["fixedCriteria"][0]["quote"]},
                                 {"criterionIndex":2,"point":sample["fixedCriteria"][1]["point"],"source":1,"quote":sample["fixedCriteria"][1]["quote"]}]}
        case = {"id":sample["id"],"prompt":prefix+json.dumps(data,ensure_ascii=False)}
        return case, data, prefix

    def test_altered_source_or_answer_and_oracle_labels_are_rejected(self):
        case, data, prefix = self.public_case()
        runner.validate_public_inputs({"cases":[case]})
        for field in ("learnerAnswer","question","expected"):
            altered = {**data,field:"私密数据或参考标签"}
            with self.assertRaises(ValueError):
                runner.validate_public_inputs({"cases":[{"id":case["id"],"prompt":prefix+json.dumps(altered)}]})

    def test_duplicate_keys_cannot_hide_private_text_in_an_approved_public_prompt(self):
        case, data, prefix = self.public_case()
        duplicated = '{"learnerAnswer":"PRIVATE_FIXTURE_MUST_NOT_BE_SENT",' + json.dumps(data,ensure_ascii=False)[1:]
        with self.assertRaises(ValueError):
            runner.validate_public_inputs({"cases":[{**case,"prompt":prefix+duplicated}]})
        with self.assertRaises(ValueError):
            runner.strict_json_loads('{"cases":[],"cases":[1]}')
    def test_duplicate_case_cannot_silently_repeat_a_paid_request(self):
        case, _, _ = self.public_case()
        with self.assertRaises(ValueError):
            runner.validate_public_inputs({"cases":[case,case]})

if __name__ == "__main__":
    unittest.main()
