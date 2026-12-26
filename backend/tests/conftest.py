"""Pytest configuration for SBS backend tests.

Pre-audit functional test suites run with SBS_TESTING=1 so legacy fixtures
(e.g. direct login by participant code without email OTP onboarding, back-to-back
OTP resend tests, and 2027-05-17 meeting fixtures) keep passing without weakening
production defaults in main.py.

Security audit regression tests in test_security_baturin.py ALWAYS run with
SBS_TESTING unset and SBS_ENV=production to verify strict production defaults.
"""
import os
import pytest


@pytest.fixture(autouse=True)
def _sbs_testing_mode_scope(request, monkeypatch):
    # Legacy permanent-code login is disabled in production; existing test
    # helpers still use it to mint tokens, so enable it explicitly in pytest.
    monkeypatch.setenv('SBS_ALLOW_LEGACY_CODE_LOGIN', '1')
    if request.path.name == 'test_security_baturin.py':
        monkeypatch.delenv('SBS_TESTING', raising=False)
        monkeypatch.setenv('SBS_ENV', 'production')
    elif 'SBS_TESTING' not in os.environ:
        monkeypatch.setenv('SBS_TESTING', '1')
