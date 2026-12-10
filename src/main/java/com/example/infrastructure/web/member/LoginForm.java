package com.example.infrastructure.web.member;

/** ログインの入力欄。再表示時にパスワードは返さない。 */
public record LoginForm(String email, String password) {

    static LoginForm blank() {
        return new LoginForm("", "");
    }

    LoginForm withoutPassword() {
        return new LoginForm(email == null ? "" : email, "");
    }
}
