package app.mirrordeck;

interface IPrivileged {
    String call(String command) = 1;
    void destroy() = 16777114; // the id Shizuku calls to end the service
}
