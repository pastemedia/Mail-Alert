import unittest
from cloud_preflight import validate

class TestConfig(unittest.TestCase):
    def setUp(self):
        self.client="123-web.apps.googleusercontent.com"
        self.sha="a0"*20
        self.url="https://asia-south1-mailalert-demo.cloudfunctions.net/register"
        self.app={"client_info":{"android_client_info":{"package_name":"app.mailalert"},"mobilesdk_app_id":"1:123:android:demo"},
                  "api_key":[{"current_key":"example"}],"oauth_client":[{"client_type":3,"client_id":self.client},
                    {"client_type":1,"android_info":{"package_name":"app.mailalert","certificate_hash":self.sha}}]}
        self.config={"project_info":{"project_id":"mailalert-demo","project_number":"123"},"client":[self.app]}
    def check(self,**change):
        inputs=dict(project="mailalert-demo",config=self.config,client=self.client,endpoint=self.url,sha=self.sha)
        return validate(**{**inputs,**change})
    def test_valid(self):
        self.assertTrue(self.check())
    def test_wrong_identity(self):
        for key in ("project","client","sha"):
            with self.assertRaises(ValueError): self.check(**{key:"wrong"})
    def test_wrong_destination(self):
        for url in (self.url+"?redirect=elsewhere",self.url.replace("https","http"),self.url.replace("mailalert-demo","other")):
            with self.assertRaises(ValueError): self.check(endpoint=url)
    def test_no_registration(self):
        self.app["oauth_client"]=[]
        with self.assertRaises(ValueError): self.check()
