import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch

spec=importlib.util.spec_from_file_location('evaluator',Path(__file__).resolve().parents[2]/'scripts/evaluate_rag.py')
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)

class EvaluationTests(unittest.TestCase):
    def case(self,answerable=True):
        return {'id':'T1','question':'测试','answerable':answerable,'goldSources':[{'faqId':'A'},{'faqId':'B'}] if answerable else [],'requiredFactGroups':[]}
    def test_hit_is_not_multi_source_recall_and_duplicate_chunks_do_not_inflate_recall(self):
        hits=[{'faqId':'A','score':.9},{'faqId':'A','score':.8}]
        with patch.object(m,'api',side_effect=[{'status':200,'body':hits,'latencyMs':1},{'status':200,'body':{'answered':False,'citations':[],'reason':'INSUFFICIENT_EVIDENCE'},'latencyMs':1}]):
            row=m.evaluate(self.case(),'http://test',.45)
        self.assertTrue(row['retrievalMetrics']['hitAt3'])
        self.assertEqual(.5,row['retrievalMetrics']['recallAt3'])
        self.assertIn('RETRIEVAL_MISS',row['errors'])
        self.assertFalse(row['correct'])
    def test_service_error_is_not_a_correct_refusal(self):
        with patch.object(m,'api',side_effect=[{'status':200,'body':[],'latencyMs':1},{'status':502,'body':{'code':'MODEL_HTTP_ERROR'},'latencyMs':1}]):
            row=m.evaluate(self.case(False),'http://test',.45)
        self.assertFalse(row['correct']);self.assertIn('RAG_SERVICE_ERROR',row['errors'])
    def test_abstention_is_correct_only_for_known_reason_and_empty_citations(self):
        for reason,expected in [('NO_RELEVANT_KNOWLEDGE',True),('UNVERIFIED_MODEL_OUTPUT',False)]:
            with patch.object(m,'api',side_effect=[{'status':200,'body':[],'latencyMs':1},{'status':200,'body':{'answered':False,'citations':[],'reason':reason},'latencyMs':1}]):
                row=m.evaluate(self.case(False),'http://test',.45)
            self.assertEqual(expected,row['correct'])
    def test_threshold_miss_is_separate_from_raw_retrieval_miss(self):
        hits=[{'faqId':'A','score':.5},{'faqId':'B','score':.3}]
        with patch.object(m,'api',side_effect=[{'status':200,'body':hits,'latencyMs':1},{'status':200,'body':{'answered':False,'citations':[],'reason':'INSUFFICIENT_EVIDENCE'},'latencyMs':1}]):
            row=m.evaluate(self.case(),'http://test',.45)
        self.assertEqual(1,row['retrievalMetrics']['recallAt5']);self.assertIn('THRESHOLD_FILTERED',row['errors'])
        self.assertNotIn('RETRIEVAL_MISS',row['errors'])

if __name__=='__main__':unittest.main()
