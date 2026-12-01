package com.smartelectronicsupermarket.ai.adapter;

import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import com.smartelectronicsupermarket.ai.MockAiOnly;
import com.smartelectronicsupermarket.ai.dto.CrossSellCandidate;

@Component
@MockAiOnly
public class GeminiAdapter implements LlmAdapter {

    private static final Logger log = LoggerFactory.getLogger(GeminiAdapter.class);
    private static final String MODEL_NAME = "mock-gemini-v1";

    @Override
    public String getProviderName() {
        return "GEMINI";
    }

    @Override
    public CallResult generateCrossSell(List<String> skuIds, String storeId) {
        long start = System.currentTimeMillis();

        List<CrossSellCandidate> items = new ArrayList<>();
        for (String sku : skuIds) {
            String upper = sku.toUpperCase();
            if (upper.contains("IP") || upper.contains("PHONE") || upper.contains("SS") || upper.contains("SMART")) {
                items.add(new CrossSellCandidate("ACC-SCR-GLASS",
                        "Kính cường lực 9H bảo vệ chống trầy xước va đập tối ưu"));
                items.add(new CrossSellCandidate("ACC-CHG-20W",
                        "Củ sạc Type-C chuẩn sạc nhanh Power Delivery 20W"));
                items.add(new CrossSellCandidate("AUD-TWS-PRO",
                        "Tai nghe không dây Bluetooth TWS chống ồn chủ động ANC"));
            } else if (upper.contains("TV") || upper.contains("OLED") || upper.contains("QLED")) {
                items.add(new CrossSellCandidate("ACC-MNT-TILT",
                        "Giá treo tivi thông minh điều chỉnh góc nghiêng chống chói"));
                items.add(new CrossSellCandidate("ACC-CBL-HDMI21",
                        "Cáp HDMI 2.1 siêu tốc hỗ trợ 4K 120Hz mượt mà"));
                items.add(new CrossSellCandidate("ACC-SOC-SURGE",
                        "Ổ cắm điện đa năng chống sét lan truyền bảo vệ bo mạch"));
            } else {
                items.add(new CrossSellCandidate("ACC-GEN-ESSENTIAL",
                        "Phụ kiện thiết yếu tương thích chuẩn SASMS"));
            }
        }

        long duration = System.currentTimeMillis() - start;
        log.debug("Mock cross-sell generated {} candidates", items.size());
        return new CallResult(items, new LlmCallLog("MOCK", modelVersion(), duration, 0, 0, true, null));
    }

    @Override
    public String modelVersion() {
        return MODEL_NAME;
    }
}
