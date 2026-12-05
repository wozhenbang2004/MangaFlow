#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <dwmapi.h>
#include <dispatcherqueue.h>
#include <windows.ui.composition.interop.h>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.System.h>
#include <winrt/Windows.UI.Composition.Desktop.h>
#include <winrt/Windows.UI.Composition.h>

#include <atomic>
#include <cstdio>
#include <new>

namespace {
using namespace winrt;
using namespace Windows::UI::Composition;
using Windows::System::DispatcherQueueController;

constexpr wchar_t windowClass[] = L"KayoLiveDesktopBackdrop";
constexpr UINT visibilityMessage = WM_APP + 1;
thread_local HWND trackedHost = nullptr;
thread_local HWND trackingSurface = nullptr;

void CALLBACK onHostLocationChange(HWINEVENTHOOK, DWORD, HWND window, LONG object, LONG child, DWORD, DWORD) {
    if (trackingSurface && window == trackedHost && object == OBJID_WINDOW && child == CHILDID_SELF)
        PostMessageW(trackingSurface, visibilityMessage, 0, 0);
}

struct Backdrop {
    explicit Backdrop(HWND window) : host(window) {}
    HWND host;
    HANDLE stop = nullptr;
    HANDLE thread = nullptr;
    std::atomic<HWND> surface{nullptr};
    std::atomic<bool> visible{true};
    std::atomic<int> state{0};
    std::atomic<int> references{2};
};

void releaseBackdrop(Backdrop* model) noexcept {
    if (model->references.fetch_sub(1) != 1) return;
    CloseHandle(model->thread);
    CloseHandle(model->stop);
    delete model;
}

// The AWT window remains the foreground window and the sole input target.
LRESULT CALLBACK backdropProc(HWND window, UINT message, WPARAM wParam, LPARAM lParam) {
    switch (message) {
        case WM_NCHITTEST: return HTTRANSPARENT;
        case WM_MOUSEACTIVATE: return MA_NOACTIVATE;
        case WM_ERASEBKGND: return 1;
        case visibilityMessage: return 0;
        default: return DefWindowProcW(window, message, wParam, lParam);
    }
}

void updateBounds(Backdrop const& model, HWND surface, SpriteVisual const& visual,
                  CompositionRoundedRectangleGeometry const& clip, RECT& previous, UINT& previousDpi) {
    RECT bounds{};
    if (!model.visible.load() || !IsWindowVisible(model.host) || IsIconic(model.host) ||
        !GetWindowRect(model.host, &bounds)) {
        if (IsWindowVisible(surface)) ShowWindow(surface, SW_HIDE);
        return;
    }
    const auto width = bounds.right - bounds.left;
    const auto height = bounds.bottom - bounds.top;
    if (width <= 0 || height <= 0) return;

    const auto dpi = GetDpiForWindow(model.host);
    const auto safeDpi = dpi ? dpi : 96U;
    if (!EqualRect(&bounds, &previous) || safeDpi != previousDpi) {
        const float scale = static_cast<float>(safeDpi) / 96.0f;
        const float radius = IsZoomed(model.host) ? 0.0f : 22.0f * scale;
        visual.Size({static_cast<float>(width), static_cast<float>(height)});
        clip.Size(visual.Size());
        clip.CornerRadius({radius, radius});
        if (SetWindowPos(surface, model.host, bounds.left, bounds.top, width, height,
                         SWP_NOACTIVATE | SWP_NOOWNERZORDER | SWP_SHOWWINDOW)) {
            previous = bounds;
            previousDpi = safeDpi;
        } else {
            ShowWindow(surface, SW_HIDE);
        }
    } else if (!IsWindowVisible(surface) || GetWindow(surface, GW_HWNDPREV) != model.host) {
        // Keep the material directly below its host when other windows are activated.
        SetWindowPos(surface, model.host, 0, 0, 0, 0,
                     SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_NOOWNERZORDER | SWP_SHOWWINDOW);
    }
}

void logCompositionFailure(char const* stage, HRESULT error) noexcept {
    char message[140]{};
    const int count = std::snprintf(message, sizeof(message), "Kayo: native backdrop %s returned 0x%08lx\n",
                                    stage, static_cast<unsigned long>(error));
    const HANDLE stream = GetStdHandle(STD_ERROR_HANDLE);
    if (stream != nullptr && stream != INVALID_HANDLE_VALUE && count > 0) {
        DWORD written = 0;
        WriteFile(stream, message, static_cast<DWORD>(count), &written, nullptr);
    }
}

DWORD WINAPI runBackdrop(void* opaque) noexcept {
    auto& model = *static_cast<Backdrop*>(opaque);
    HWND surface = nullptr;
    HWINEVENTHOOK locationHook = nullptr;
    DPI_AWARENESS_CONTEXT oldDpi = SetThreadDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    bool apartment = false;
    char const* stage = "dispatcher";
    try {
        init_apartment(apartment_type::single_threaded);
        apartment = true;
        DispatcherQueueController dispatch{nullptr};
        DispatcherQueueOptions options{sizeof(DispatcherQueueOptions), DQTYPE_THREAD_CURRENT, DQTAT_COM_NONE};
        check_hresult(CreateDispatcherQueueController(options,
            reinterpret_cast<ABI::Windows::System::IDispatcherQueueController**>(put_abi(dispatch))));

        HINSTANCE module = nullptr;
        if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                                reinterpret_cast<LPCWSTR>(&backdropProc), &module)) throw_last_error();
        WNDCLASSEXW type{sizeof(WNDCLASSEXW)};
        type.lpfnWndProc = backdropProc;
        type.hInstance = module;
        type.lpszClassName = windowClass;
        if (!RegisterClassExW(&type) && GetLastError() != ERROR_CLASS_ALREADY_EXISTS) throw_last_error();

        surface = CreateWindowExW(WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE | WS_EX_TRANSPARENT |
                                  WS_EX_NOREDIRECTIONBITMAP, windowClass, L"",
                                  WS_POPUP | WS_DISABLED, 0, 0, 1, 1, nullptr, nullptr, module, nullptr);
        if (!surface) throw_last_error();

        stage = "DWM backdrop attribute";
        const BOOL enable = TRUE;
        check_hresult(DwmSetWindowAttribute(surface, DWMWA_USE_HOSTBACKDROPBRUSH, &enable, sizeof(enable)));
        const COLORREF noBorder = DWMWA_COLOR_NONE;
        DwmSetWindowAttribute(surface, DWMWA_BORDER_COLOR, &noBorder, sizeof(noBorder));

        // Same desktop-target arrangement as the Win32 Acrylic sample. The Host
        // backdrop is sampled by Windows before drawing this window.
        stage = "desktop composition target";
        Compositor compositor;
        Windows::UI::Composition::Desktop::DesktopWindowTarget target{nullptr};
        check_hresult(compositor.as<ABI::Windows::UI::Composition::Desktop::ICompositorDesktopInterop>()
            ->CreateDesktopWindowTarget(surface, FALSE,
                reinterpret_cast<ABI::Windows::UI::Composition::Desktop::IDesktopWindowTarget**>(put_abi(target))));
        stage = "host backdrop brush";
        const auto basis = compositor.CreateHostBackdropBrush();
        const auto backdrop = compositor.CreateSpriteVisual();
        backdrop.Brush(basis);
        const auto clip = compositor.CreateRoundedRectangleGeometry();
        const auto sheet = compositor.CreateContainerVisual();
        sheet.Clip(compositor.CreateGeometricClip(clip));
        sheet.Children().InsertAtBottom(backdrop);
        stage = "root visual";
        target.Root(sheet);
        model.surface.store(surface);
        trackedHost = model.host;
        trackingSurface = surface;
        DWORD process = 0;
        const DWORD thread = GetWindowThreadProcessId(model.host, &process);
        if (thread != 0) locationHook = SetWinEventHook(EVENT_OBJECT_LOCATIONCHANGE, EVENT_OBJECT_LOCATIONCHANGE,
            nullptr, onHostLocationChange, process, thread, WINEVENT_OUTOFCONTEXT);

        RECT previous{};
        UINT previousDpi = 0;
        updateBounds(model, surface, backdrop, clip, previous, previousDpi);
        model.state.store(1);
        while (IsWindow(model.host)) {
            const DWORD wait = MsgWaitForMultipleObjectsEx(1, &model.stop, 33, QS_ALLINPUT, MWMO_INPUTAVAILABLE);
            if (wait == WAIT_OBJECT_0 || wait == WAIT_FAILED) break;
            MSG message{};
            while (PeekMessageW(&message, nullptr, 0, 0, PM_REMOVE)) {
                TranslateMessage(&message);
                DispatchMessageW(&message);
            }
            updateBounds(model, surface, backdrop, clip, previous, previousDpi);
        }
        if (locationHook) {
            UnhookWinEvent(locationHook);
            locationHook = nullptr;
        }
        trackingSurface = nullptr;
        model.surface.store(nullptr);
        target.Root(nullptr);
        DestroyWindow(surface);
        surface = nullptr;
        const auto shutdown = dispatch.ShutdownQueueAsync();
        while (shutdown.Status() == Windows::Foundation::AsyncStatus::Started) {
            MsgWaitForMultipleObjectsEx(0, nullptr, 20, QS_ALLINPUT, MWMO_INPUTAVAILABLE);
            MSG message{};
            while (PeekMessageW(&message, nullptr, 0, 0, PM_REMOVE)) DispatchMessageW(&message);
        }
    } catch (hresult_error const& error) {
        logCompositionFailure(stage, error.code().value);
        model.state.store(error.code().value);
    } catch (...) {
        model.state.store(-1);
    }
    if (locationHook) UnhookWinEvent(locationHook);
    trackingSurface = nullptr;
    trackedHost = nullptr;
    model.surface.store(nullptr);
    if (surface) DestroyWindow(surface);
    if (apartment) uninit_apartment();
    if (oldDpi) SetThreadDpiAwarenessContext(oldDpi);
    releaseBackdrop(&model);
    return 0;
}
}

extern "C" __declspec(dllexport) Backdrop* kayo_glass_open(HWND host) noexcept {
    if (!host || !IsWindow(host)) return nullptr;
    auto model = new (std::nothrow) Backdrop(host);
    if (!model) return nullptr;
    model->stop = CreateEventW(nullptr, TRUE, FALSE, nullptr);
    if (model->stop) model->thread = CreateThread(nullptr, 0, runBackdrop, model, 0, nullptr);
    if (model->thread) return model;
    if (model->stop) CloseHandle(model->stop);
    delete model;
    return nullptr;
}

extern "C" __declspec(dllexport) int kayo_glass_status(Backdrop const* model) noexcept {
    return model ? model->state.load() : -1;
}

extern "C" __declspec(dllexport) void kayo_glass_visible(Backdrop* model, int visible) noexcept {
    if (!model) return;
    const bool newVisibility = visible != 0;
    if (model->visible.exchange(newVisibility) == newVisibility) return;
    if (const HWND surface = model->surface.load()) PostMessageW(surface, visibilityMessage, 0, 0);
}

extern "C" __declspec(dllexport) void kayo_glass_close(Backdrop* model) noexcept {
    if (!model) return;
    SetEvent(model->stop);
    releaseBackdrop(model);
}
