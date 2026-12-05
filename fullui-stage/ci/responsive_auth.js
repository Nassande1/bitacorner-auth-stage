(function () {
    'use strict';

  function installResponsiveAuthHelp() {
    var viewport = document.querySelector('meta[name="viewport"]');
    if (!viewport) {
      viewport = document.createElement('meta');
      viewport.name = 'viewport';
      document.head.appendChild(viewport);
    }
    viewport.setAttribute('content', 'width=device-width, initial-scale=1, viewport-fit=cover');

    var action = document.querySelector(
      'a[href^="bitacorner-auth://google"], [data-auth-action="google"], button[onclick*="bitacorner-auth://google"]'
    );
    if (!action) return;

    var hint = document.createElement('p');
    hint.className = 'bc-auth-hint';
    hint.id = 'bc-google-account-help';
    hint.setAttribute('role', 'note');
    hint.textContent = 'New to Bitacorner? Your first successful Google sign-in creates your account. Use the same Google account next time. An internet connection and compatible Google Play services are required.';
    action.setAttribute('aria-describedby', [action.getAttribute('aria-describedby'), hint.id].filter(Boolean).join(' '));
    var container = action.closest('[role="dialog"], .auth-card, .auth-panel, .auth-modal, .login-card, .login-panel, .login-modal, .signup-card, .signup-panel, .signup-modal') || action.parentElement;
    if (container) container.insertBefore(hint, container.firstChild);
    else action.insertAdjacentElement('beforebegin', hint);

    var previousStateHandler = window.bitacornerNativeAuthState;
    window.bitacornerNativeAuthState = function (state, message) {
      hint.hidden = state === 'signed_in';
      if (typeof previousStateHandler === 'function') previousStateHandler(state, message);
    };
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', installResponsiveAuthHelp, { once: true });
  } else {
    installResponsiveAuthHelp();
  }
}());
