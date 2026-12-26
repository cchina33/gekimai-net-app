(function() {
    function notifyToast(msg) {
        if (window.AndroidBridge && typeof window.AndroidBridge.showToast === "function") {
            window.AndroidBridge.showToast(msg);
        }
    }

    function logError(msg) {
        console.error(msg);
        if (window.AndroidBridge && typeof window.AndroidBridge.logError === "function") {
            window.AndroidBridge.logError(msg);
        }
    }

    try {
        const url = window.location.href || "";
        let results = [];

        // ==========================================
        // ① オンゲキのプレイ履歴集計処理
        // ==========================================
        if (url.startsWith("https://ongeki-net.com/ongeki-mobile/record/playlog/")) {
            const dateSpans = document.querySelectorAll('span.f_r.f_12.h_10');
            const playCountByDay = {};

            dateSpans.forEach(span => {
                const text = (span.textContent || "").trim();
                const date = text.split(/\s+/)[0];
                if (date) {
                    playCountByDay[date] = (playCountByDay[date] || 0) + 1;
                }
            });

            for (const date in playCountByDay) {
                const count = playCountByDay[date];
                const totalGP = count * 40;
                const cost = Math.ceil(totalGP / 120) * 100;
                results.push({ date, count, cost, totalGP });
            }
        }
        // ==========================================
        // ② maimaiのプレイ履歴集計処理
        // ==========================================
        else if (url.startsWith("https://maimaidx.jp/maimai-mobile/record/")) {
            const playCountPerDay = {};
            let lastDay = null;
            let lastTrack = null;

            document.querySelectorAll(".playlog_top_container").forEach(container => {
                const spans = container.querySelectorAll(".sub_title span");
                if (spans.length >= 2) {
                    const track = (spans[0].textContent || "").trim();
                    const day = (spans[1].textContent || "").trim().split(/\s+/)[0];
                    if (day) {
                        if (track === "TRACK 01") {
                            playCountPerDay[day] = (playCountPerDay[day] || 0) + 1;
                        }
                        lastDay = day;
                        lastTrack = track;
                    }
                }
            });

            if (lastDay && lastTrack !== "TRACK 01") {
                playCountPerDay[lastDay] = (playCountPerDay[lastDay] || 0) + 1;
            }

            Object.entries(playCountPerDay).forEach(([day, count]) => {
                results.push({ date: day, count, cost: count * 100 });
            });
        }
        // ==========================================
        // ③ CHUNITHM-NETのプレイ履歴集計処理
        // ==========================================
        else if (url.startsWith("https://new.chunithm-net.com/chuni-mobile/html/mobile/record/playlog")) {
            const playCountPerDay = {};
            let lastDay = null;
            let lastTrackNum = null;

            let rows = document.querySelectorAll(".frame02.w400");
            if (!rows || rows.length === 0) {
                rows = document.querySelectorAll(".frame02");
            }

            rows.forEach(row => {
                const dateEl = row.querySelector(".play_datalist_date");
                const trackEl = row.querySelector(".play_track_text");
                if (!dateEl || !trackEl) return;

                const day = (dateEl.textContent || "").trim().split(/\s+/)[0];
                const trackMatch = (trackEl.textContent || "").trim().match(/TRACK\s*0*(\d+)/i);
                if (!day || !trackMatch) return;

                const trackNum = parseInt(trackMatch[1], 10);
                if (Number.isNaN(trackNum)) return;

                if (trackNum === 1) {
                    playCountPerDay[day] = (playCountPerDay[day] || 0) + 1;
                }
                lastDay = day;
                lastTrackNum = trackNum;
            });

            if (lastDay && lastTrackNum !== 1) {
                playCountPerDay[lastDay] = (playCountPerDay[lastDay] || 0) + 1;
            }

            Object.entries(playCountPerDay).forEach(([day, count]) => {
                results.push({ date: day, count, cost: count * 100 });
            });
        } else {
            notifyToast("オンゲキ / maimai / チュウニズムのプレイ履歴ページで実行してください");
            return;
        }

        // 日付の新しい順にソート
        results.sort((a, b) => b.date.localeCompare(a.date));

        // ==========================================
        // 💡 Androidの窓口（Bridge）へデータを送信
        // ==========================================
        if (window.AndroidBridge && typeof window.AndroidBridge.sendResults === "function") {
            window.AndroidBridge.sendResults(JSON.stringify(results));
        }
    } catch (e) {
        const msg = e && e.message ? e.message : String(e);
        logError("PlayTally error: " + msg);
        notifyToast("集計エラー: " + msg);
    }
})();