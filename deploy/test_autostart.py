import unittest
from unittest.mock import patch

import release


class BootTest(unittest.TestCase):
    def test_managed_release_uses_the_same_unit_on_stop_and_start(self):
        name = 'qy001-1234567890'
        with patch.object(release, 'run', return_value='401') as remote, \
             patch.object(release, 'validate', return_value={'isolated': False}), \
             patch.object(release, 'CURRENT'):
            release.stop(None, name)
            release.start(None, name)
        commands = [call.args[1] for call in remote.call_args_list]
        unit = 'qianyanim-001-' + name + '.service'
        self.assertIn('systemctl disable --now ' + unit, commands[0])
        self.assertIn('systemctl enable --now ' + unit, commands[1])

    def test_never_supervise_a_fault_or_rehearsal_container(self):
        for name in ('qy001-fault-1234', 'qy001-006-messaging-0123456789', 'qy001-rollback-1234'):
            with patch.object(release, 'run', return_value='401') as remote:
                release.stop(None, name, True)
                self.assertNotIn('systemctl', remote.call_args.args[1])
