(async () => {
    function notifyToast(msg) {
        if (window.AndroidBridge && typeof window.AndroidBridge.showToast === "function") {
            window.AndroidBridge.showToast(msg);
        }
    }

    if (!window.location.hostname || !window.location.hostname.includes('ongeki-net.com')) {
        notifyToast("オンゲキ-NET上で実行してください");
        return;
    }

    const storyBaseURL = "https://ongeki-net.com/ongeki-mobile/record/storyDetail/?story=";
    const memoryBaseURL = "https://ongeki-net.com/ongeki-mobile/record/memoryChapterDetail/?idx=";
    const storyIDs = [1, 2, 3, 4, 5];
    const memoryIDs = [70001, 70002, 70003, 70004, 70005, 70099];

    let totalJewels = 0;
    let loginRequired = false;
    const fetchJewels = async (url) => {
        try {
            const res = await fetch(url, { credentials: 'include' });
            if (!res.ok) throw new Error("HTTP " + res.status);
            const html = await res.text();
            const doc = new DOMParser().parseFromString(html, "text/html");
            if (doc.querySelector('input[name="segaId"]')) {
                loginRequired = true;
                return;
            }
            const jewelElement = doc.querySelector('.story_jewel_block span, .memory_jewel_block span');
            if (jewelElement) {
                const count = parseInt(jewelElement.innerText.trim().replace(/,/g, ''), 10) || 0;
                totalJewels += count;
            }
        } catch (e) {
            console.error("Fetch error:", e);
        }
    };

    const promises = [];
    storyIDs.forEach(id => promises.push(fetchJewels(storyBaseURL + id)));
    memoryIDs.forEach(id => promises.push(fetchJewels(memoryBaseURL + id)));

    await Promise.all(promises);

    if (loginRequired) {
        notifyToast("オンゲキ-NETにログインしてください");
        return;
    }
    if (window.AndroidBridge && window.AndroidBridge.receiveJewelsForCalc) {
        window.AndroidBridge.receiveJewelsForCalc(totalJewels);
    }
})();
