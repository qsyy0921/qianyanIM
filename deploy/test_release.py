import unittest
from unittest.mock import patch
import release as controller

class ReleaseTest(unittest.TestCase):
    def test_compatible_only_with_matching_release_policy(self):
        v5=dict(schema=5,authorization=3,jar="jar",config="config")
        v4=dict(v5,schema=4,authorization=2)
        controller.compatible(v5,"5|3",["jar","config"])
        for item,floor in [(v4,"5|3"),(v5,"4|2"),(v5,"5|2"),(dict(v5,schema=6),"6|3")]:
            with self.assertRaises(RuntimeError):
                controller.compatible(item,floor,["jar","config"])
    def test_group_policy(self):
        v6=dict(schema=6,authorization=4,jar="jar",config="config")
        controller.compatible(v6,"6|4",["jar","config"])
        for schema,auth in [(4,2),(5,3),(6,3)]:
            with self.assertRaises(RuntimeError):
                controller.compatible(dict(v6,schema=schema,authorization=auth),"6|4",["jar","config"])

    def test_personal_policy(self):
        v7=dict(schema=7,authorization=5,jar="jar",config="config")
        controller.compatible(v7,"7|5",["jar","config"])
        for schema,auth in [(5,3),(6,4),(7,4)]:
            with self.assertRaises(RuntimeError):
                controller.compatible(dict(v7,schema=schema,authorization=auth),"7|5",["jar","config"])

    def test_floor_and_digest(self):
        valid=dict(schema=4,authorization=2,jar="jar",config="config")
        controller.compatible(valid,"4|2",["jar","config"])
        for item,floor,actual in [({},"4|2",["jar","config"]),(valid,"",["jar","config"]),
                                 (valid,"4|3",["jar","config"]),(valid,"4|2",["jar","bad"]),
                                 (valid,"4|2",["bad","config"])]:
            with self.assertRaises(RuntimeError):
                controller.compatible(item,floor,actual)

    def test_fail_closed(self):
        with patch.object(controller,"validate",side_effect=RuntimeError),patch.object(controller,"run") as run:
            for operation in [controller.start,controller.activate]:
                with self.assertRaises(RuntimeError): operation(None,"qy001-old")
            run.assert_not_called()

    def test_rollback(self):
        for allowed in (True,False):
            starts=[]
            def verify(app,name):
                if name=="qy001-old" and not allowed: raise RuntimeError()
            def run(app,command,**kwargs):
                if "run --detach" in command:
                    starts.append("previous" if "qy001-old" in command else "candidate")
                    if starts[-1]=="candidate": raise RuntimeError()
                return "401"
            with patch.object(controller,"CURRENT") as path,patch.object(controller,"stop"), \
                 patch.object(controller,"run",side_effect=run),patch.object(controller,"validate",side_effect=verify):
                path.read_text.return_value="qy001-old"
                with self.assertRaises(RuntimeError): controller.activate(None,"qy001-new")
                self.assertEqual(starts,["candidate","previous"] if allowed else ["candidate"])

    def test_first_start_and_restart_read_policy_each_time(self):
        with patch.object(controller,"CURRENT") as path,patch.object(controller,"run",return_value="401") as run, \
             patch.object(controller,"validate") as check,patch.object(controller,"stop") as stop:
            path.exists.return_value=False
            controller.activate(None,"qy001-a")
            stop.assert_not_called()
            self.assertEqual(check.call_count,2)
            path.exists.return_value=True
            path.read_text.return_value="qy001-a"
            check.side_effect=RuntimeError("lost policy")
            before=run.call_count
            with self.assertRaises(RuntimeError): controller.activate(None,"qy001-b")
            with self.assertRaises(RuntimeError): controller.start(None,"qy001-a")
            self.assertEqual(run.call_count,before)
            stop.assert_not_called()

    def test_interruption_after_stop_stays_closed_until_validated(self):
        with patch.object(controller,"CURRENT") as path,patch.object(controller,"run",return_value="401") as run, \
             patch.object(controller,"validate",side_effect=[None,RuntimeError(),RuntimeError(),None]) as check, \
             patch.object(controller,"stop") as stop:
            path.read_text.return_value="qy001-old"
            with self.assertRaises(RuntimeError): controller.activate(None,"qy001-new")
            run.assert_not_called()
            path.write_text.assert_not_called()
            controller.start(None,"qy001-new")
            path.write_text.assert_called_once_with("qy001-new")
            self.assertEqual(check.call_count,4)
