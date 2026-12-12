#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <pdh.h>
#include <pdhmsg.h>
#include <algorithm>
#include <cmath>
#include <memory>
#include <string>
#include <string_view>
#include <vector>

namespace {
struct EngineQuery {
    PDH_HQUERY query{};
    PDH_HCOUNTER counter{};
    std::wstring prefix = L"pid_" + std::to_wstring(GetCurrentProcessId()) + L"_";
    std::vector<PDH_FMT_COUNTERVALUE_ITEM_W> buffer;
    bool primed = false;

    ~EngineQuery() {
        if (query) PdhCloseQuery(query);
    }

    // Leave the instance wildcard live as codecs and graphics contexts change.
    bool sample(DWORD& count) {
        constexpr auto stride = sizeof(PDH_FMT_COUNTERVALUE_ITEM_W);
        constexpr DWORD format = PDH_FMT_DOUBLE | PDH_FMT_NOCAP100;
        DWORD bytes = static_cast<DWORD>(buffer.size() * stride);
        if (bytes) {
            const auto status = PdhGetFormattedCounterArrayW(counter, format, &bytes, &count, buffer.data());
            if (status != PDH_MORE_DATA) return status == ERROR_SUCCESS;
        }
        // PDH only guarantees a valid size estimate on a zero-length request.
        bytes = 0;
        if (PdhGetFormattedCounterArrayW(counter, format, &bytes, &count, nullptr) != PDH_MORE_DATA ||
            !bytes || bytes > 16 * 1024 * 1024) return false;
        buffer.resize((bytes + stride - 1) / stride);
        return PdhGetFormattedCounterArrayW(counter, format, &bytes, &count, buffer.data()) == ERROR_SUCCESS;
    }
};
}

extern "C" __declspec(dllexport) EngineQuery* kayo_gpu_open() noexcept {
    try {
        auto meter = std::make_unique<EngineQuery>();
        if (PdhOpenQueryW(nullptr, 0, &meter->query) != ERROR_SUCCESS ||
            PdhAddEnglishCounterW(meter->query, L"\\GPU Engine(*)\\Utilization Percentage",
                0, &meter->counter) != ERROR_SUCCESS) return nullptr;
        return meter.release();
    } catch (...) { return nullptr; }
}

// 1 = a measured process engine, 0 = warming up or absent, -1 = use the compatibility reader.
extern "C" __declspec(dllexport) int kayo_gpu_read(EngineQuery* meter, wchar_t* kind, int capacity,
    double* percent) noexcept {
    if (!meter || !kind || capacity < 2 || !percent) return -1;
    try {
        if (PdhCollectQueryData(meter->query) != ERROR_SUCCESS) return -1;
        if (!meter->primed) {
            meter->primed = true;
            return 0;
        }
        DWORD count = 0;
        if (!meter->sample(count) || count > meter->buffer.size()) return -1;
        constexpr std::wstring_view marker = L"_engtype_";
        std::wstring_view best;
        double peak = -1;
        for (DWORD i = 0; i < count; ++i) {
            const auto& item = meter->buffer[i];
            const auto& value = item.FmtValue;
            if (!item.szName || (value.CStatus != PDH_CSTATUS_VALID_DATA &&
                value.CStatus != PDH_CSTATUS_NEW_DATA)) continue;
            const std::wstring_view name(item.szName);
            if (!name.starts_with(meter->prefix)) continue;
            const auto busy = value.doubleValue;
            if (!std::isfinite(busy) || busy < 0 || busy > 100 || busy <= peak) continue;
            peak = busy;
            const auto offset = name.find(marker);
            best = offset == name.npos ? std::wstring_view{} : name.substr(offset + marker.size());
        }
        if (peak < 0) return 0;
        const auto length = std::min(best.size(), static_cast<size_t>(capacity - 1));
        if (length) std::copy_n(best.data(), length, kind);
        kind[length] = L'\0';
        *percent = peak;
        return 1;
    } catch (...) { return -1; }
}

extern "C" __declspec(dllexport) void kayo_gpu_close(EngineQuery* meter) noexcept {
    delete meter;
}
