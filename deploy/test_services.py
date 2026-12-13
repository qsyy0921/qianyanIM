import unittest
import services
import build_services

class ServiceBoundaries(unittest.TestCase):
    def test_database_allowlist(self):
        for forbidden in ('qianyanim','postgres','qianyanim_test005','qianyanim_e2e006;drop'):
            with self.assertRaises(ValueError):
                services.allowed(forbidden)

    def test_restore_cannot_be_seeded(self):
        for database in (services.COPY, services.TWIN):
            with self.assertRaises(ValueError):
                services.prepare(None,database)

    def test_unique_owners(self):
        self.assertEqual(len(services.ROLES),6)
        for controller,owner in [('Sessions','identity'),('SocialApi','social'),('GroupApi','groups'),
                                  ('SendApi','messaging'),('ReadingApi','inbox'),('SocketConfig','realtime')]:
            self.assertEqual([r for r in services.ROLES if controller in build_services.components(r)], [owner])
        self.assertNotIn('Outbox',build_services.components('realtime'))
        self.assertNotIn('Subscriptions',build_services.components('messaging'))

    def test_fleet_quota(self):
        from fleet import definition
        configs=[definition(r,services.COPY,'qy001-006-'+r) for r in services.ROLES]
        self.assertEqual(sum(x['linux']['resources']['cpu']['quota'] for x in configs),200000)
        self.assertEqual(sum(x['linux']['resources']['memory']['limit'] for x in configs),2**31)
        self.assertEqual(len({x['mounts'][-1]['source'] for x in configs}),6)
        with self.assertRaises(ValueError):
            definition('identity','qianyanim','qy001-006-test')
