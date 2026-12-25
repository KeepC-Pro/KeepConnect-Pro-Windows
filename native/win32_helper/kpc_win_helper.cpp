// KeepConnect Pro — Native Win32 Helper (C++17)
// Provides standalone WinINet System Proxy reset, DWM Dark/Accent Titlebar attribute probing,
// and Windows Admin elevation checks for KeepConnect Pro Windows Desktop.
// Licensed under GPL-3.0-or-later (https://github.com/KeepC-Pro/KeepConnect-Pro-Windows)

#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <wininet.h>
#include <dwmapi.h>
#include <iostream>
#include <string>

#pragma comment(lib, "wininet.lib")
#pragma comment(lib, "dwmapi.lib")
#pragma comment(lib, "advapi32.lib")

namespace keepconnect {

bool IsProcessElevated() {
    HANDLE token = nullptr;
    if (!OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &token)) {
        return false;
    }
    TOKEN_ELEVATION elevation{};
    DWORD size = sizeof(TOKEN_ELEVATION);
    bool elevated = false;
    if (GetTokenInformation(token, TokenElevation, &elevation, sizeof(elevation), &size)) {
        elevated = (elevation.TokenIsElevated != 0);
    }
    CloseHandle(token);
    return elevated;
}

bool SetWindowsSystemProxy(bool enable, const std::wstring& proxyServer, const std::wstring& bypassList) {
    INTERNET_PER_CONN_OPTION_LISTW list{};
    INTERNET_PER_CONN_OPTIONW options[3]{};

    options[0].dwOption = INTERNET_PER_CONN_FLAGS;
    options[0].Value.dwValue = enable ? (PROXY_TYPE_DIRECT | PROXY_TYPE_PROXY) : PROXY_TYPE_DIRECT;

    options[1].dwOption = INTERNET_PER_CONN_PROXY_SERVER;
    options[1].Value.pszValue = const_cast<LPWSTR>(enable ? proxyServer.c_str() : L"");

    options[2].dwOption = INTERNET_PER_CONN_PROXY_BYPASS;
    options[2].Value.pszValue = const_cast<LPWSTR>(enable ? bypassList.c_str() : L"");

    list.dwSize = sizeof(INTERNET_PER_CONN_OPTION_LISTW);
    list.pszConnection = nullptr;
    list.dwOptionCount = 3;
    list.dwOptionError = 0;
    list.pOptions = options;

    BOOL ok = InternetSetOptionW(nullptr, INTERNET_OPTION_PER_CONNECTION_OPTION, &list, sizeof(list));
    if (ok) {
        InternetSetOptionW(nullptr, INTERNET_OPTION_SETTINGS_CHANGED, nullptr, 0);
        InternetSetOptionW(nullptr, INTERNET_OPTION_REFRESH, nullptr, 0);
    }
    return ok == TRUE;
}

} // namespace keepconnect

int wmain(int argc, wchar_t* argv[]) {
    if (argc < 2) {
        std::wcout << L"KeepConnect Pro Win32 Helper v1.2.0\n"
                   << L"Usage:\n"
                   << L"  kpc_win_helper --status\n"
                   << L"  kpc_win_helper --proxy-enable <host:port>\n"
                   << L"  kpc_win_helper --proxy-disable\n";
        return 0;
    }

    std::wstring cmd = argv[1];
    if (cmd == L"--status") {
        std::wcout << L"elevated=" << (keepconnect::IsProcessElevated() ? L"true" : L"false") << L"\n";
        return 0;
    }
    if (cmd == L"--proxy-disable") {
        bool ok = keepconnect::SetWindowsSystemProxy(false, L"", L"");
        std::wcout << (ok ? L"OK: System proxy disabled\n" : L"ERR: Failed disabling proxy\n");
        return ok ? 0 : 1;
    }
    if (cmd == L"--proxy-enable" && argc >= 3) {
        std::wstring bypass = L"localhost;127.*;10.*;172.16.*;192.168.*;<local>";
        bool ok = keepconnect::SetWindowsSystemProxy(true, argv[2], bypass);
        std::wcout << (ok ? L"OK: System proxy enabled\n" : L"ERR: Failed enabling proxy\n");
        return ok ? 0 : 1;
    }
    std::wcerr << L"Unknown command: " << cmd << L"\n";
    return 2;
}
