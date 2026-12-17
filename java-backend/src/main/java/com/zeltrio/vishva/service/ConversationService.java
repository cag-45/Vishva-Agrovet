package com.zeltrio.vishva.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.zeltrio.vishva.config.VishvaProperties;
import com.zeltrio.vishva.model.ChatSession;
import com.zeltrio.vishva.model.Lead;
import com.zeltrio.vishva.model.LeadStatus;
import com.zeltrio.vishva.model.ProcessedMessage;
import com.zeltrio.vishva.repository.ChatSessionRepository;
import com.zeltrio.vishva.repository.LeadRepository;
import com.zeltrio.vishva.repository.ProcessedMessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Handles incoming WhatsApp webhook events with idempotency, bilingual EN/TE routing,
 * lead persistence in PostgreSQL, and clean handoff state.
 */
@Service
public class ConversationService {

    private static final Logger log = LoggerFactory.getLogger(ConversationService.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Set<String> RESET_WORDS = Set.of("hi", "hello", "hey", "menu", "start", "namaste", "నమస్కారం");

    private record ProductOption(String enLabel, String teLabel, String customerType) {}

    private static final Map<String, ProductOption> PRODUCTS = Map.of(
            "prod_silage", new ProductOption("NutriRich Maize Silage (100kg/400kg)", "న్యూట్రిరిచ్ సైలేజ్ (100kg/400kg)", "Dairy Farmer"),
            "prod_tmr", new ProductOption("NutriRich TMR Dairy Feed (Premium/Gold)", "న్యూట్రిరిచ్ TMR దాణా", "Dairy Farmer"),
            "prod_organics", new ProductOption("NutriRich Organics & Crop Inputs", "న్యూట్రిరిచ్ ఆర్గానిక్స్ ఎరువులు", "Crop Farmer"),
            "type_dealer", new ProductOption("Dealership Inquiry (200+ Network)", "డీలర్‌షిప్ విచారణ", "Prospective Dealer"),
            "talk_sales", new ProductOption("Direct Sales Callback", "సేల్స్ టీమ్ కాల్‌బ్యాక్", "General Inquiry")
    );

    private final LeadRepository leadRepository;
    private final ChatSessionRepository sessionRepository;
    private final ProcessedMessageRepository processedMessageRepository;
    private final RegionalDeskRouter deskRouter;
    private final MetaWhatsAppClient whatsAppClient;
    private final VishvaProperties properties;

    public ConversationService(
            LeadRepository leadRepository,
            ChatSessionRepository sessionRepository,
            ProcessedMessageRepository processedMessageRepository,
            RegionalDeskRouter deskRouter,
            MetaWhatsAppClient whatsAppClient,
            VishvaProperties properties
    ) {
        this.leadRepository = leadRepository;
        this.sessionRepository = sessionRepository;
        this.processedMessageRepository = processedMessageRepository;
        this.deskRouter = deskRouter;
        this.whatsAppClient = whatsAppClient;
        this.properties = properties;
    }

    @Transactional
    public void processWebhookPayload(JsonNode root) {
        JsonNode value = root.path("entry").path(0).path("changes").path(0).path("value");
        if (value.isMissingNode()) return;

        JsonNode statuses = value.path("statuses");
        if (statuses.isArray()) {
            for (JsonNode st : statuses) {
                String status = st.path("status").asText();
                String recipient = st.path("recipient_id").asText();
                if ("failed".equals(status)) {
                    JsonNode err = st.path("errors").path(0);
                    log.error("Meta delivery failed to {} -> code {} ({})",
                            recipient, err.path("code").asText(), err.path("title").asText());
                } else {
                    log.debug("Meta status {} for {}", status, recipient);
                }
            }
        }

        JsonNode messages = value.path("messages");
        if (!messages.isArray() || messages.isEmpty()) return;

        JsonNode msg = messages.get(0);
        String msgId = msg.path("id").asText("");
        if (!msgId.isBlank() && processedMessageRepository.existsById(msgId)) {
            log.info("Skipping duplicate message {}", msgId);
            return;
        }
        if (!msgId.isBlank()) {
            processedMessageRepository.save(new ProcessedMessage(msgId));
        }

        String phone = msg.path("from").asText("").trim();
        if (phone.isBlank()) return;

        String profileName = value.path("contacts").path(0).path("profile").path("name").asText("Farmer/Dealer");
        String[] extracted = extractInput(msg);
        String userInput = extracted[0];
        String rawText = extracted[1];

        handleTurn(phone, profileName, userInput, rawText);
    }

    private String[] extractInput(JsonNode msg) {
        String type = msg.path("type").asText("");
        if ("text".equals(type)) {
            String body = msg.path("text").path("body").asText("").trim();
            return new String[]{body, body};
        }
        if ("interactive".equals(type)) {
            JsonNode btn = msg.path("interactive").path("button_reply");
            if (!btn.isMissingNode()) {
                return new String[]{btn.path("id").asText(""), btn.path("title").asText("")};
            }
            JsonNode list = msg.path("interactive").path("list_reply");
            if (!list.isMissingNode()) {
                return new String[]{list.path("id").asText(""), list.path("title").asText("")};
            }
        }
        if ("button".equals(type)) {
            String payload = msg.path("button").path("payload").asText("");
            String text = msg.path("button").path("text").asText("");
            return new String[]{payload.isBlank() ? text : payload, text};
        }
        return new String[]{"", ""};
    }

    private void handleTurn(String phone, String profileName, String userInput, String rawText) {
        String normalized = userInput == null ? "" : userInput.toLowerCase().trim();
        ChatSession session = sessionRepository.findById(phone).orElse(null);

        if (session == null || RESET_WORDS.contains(normalized)) {
            session = new ChatSession();
            session.setPhone(phone);
            session.setStep("LANGUAGE");
            session.setLang("en");
            session.setProfileName(profileName);
        }

        if (Set.of("fu_quote", "fu_call", "fu_bought", "fu_optout").contains(normalized)) {
            handleFollowupAction(phone, session, normalized);
            sessionRepository.save(session);
            return;
        }

        if ("COMPLETED".equals(session.getStep())) {
            log.info("Sales handoff message from {}: {}", phone, rawText);
            return;
        }

        if ("LANGUAGE".equals(session.getStep()) && !"lang_en".equals(normalized) && !"lang_te".equals(normalized)) {
            session.setStep("WAIT_LANGUAGE");
            sessionRepository.save(session);
            whatsAppClient.sendPayload(buildLanguageButtons(phone));
            return;
        }

        if ("WAIT_LANGUAGE".equals(session.getStep()) || "lang_en".equals(normalized) || "lang_te".equals(normalized)) {
            String lang = "lang_te".equals(normalized) ? "te" : "en";
            session.setLang(lang);
            session.setStep("WAIT_PRODUCT");
            sessionRepository.save(session);
            whatsAppClient.sendPayload(buildProductMenu(phone, lang));
            return;
        }

        if ("WAIT_PRODUCT".equals(session.getStep()) && PRODUCTS.containsKey(normalized)) {
            ProductOption opt = PRODUCTS.get(normalized);
            boolean isTe = "te".equals(session.getLang());
            String label = isTe ? opt.teLabel() : opt.enLabel();
            session.setProductId(normalized);
            session.setProductLabel(label);
            session.setCustomerType(opt.customerType());
            session.setStep("WAIT_DISTRICT");
            sessionRepository.save(session);

            String prompt = isTe
                    ? "మీరు *" + label + "* ఎంచుకున్నారు.\n\nదయచేసి మీ *జిల్లా & మండలం* పేరు పంపండి (ఉదా: నిజామాబాద్ / డిచ్‌పల్లి):"
                    : "You selected *" + label + "*.\n\nPlease reply with your *District & Mandal* (e.g. Nizamabad / Karimnagar):";
            whatsAppClient.sendPayload(textPayload(phone, prompt));
            return;
        }

        if ("WAIT_DISTRICT".equals(session.getStep()) && !rawText.isBlank()) {
            boolean isTe = "te".equals(session.getLang());
            boolean isDealer = "type_dealer".equals(session.getProductId());
            session.setDistrict(rawText.trim());
            session.setStep("WAIT_QUANTITY");
            sessionRepository.save(session);

            String prompt;
            if (isTe) {
                prompt = isDealer
                        ? "మీ *షాప్/బిజినెస్ పేరు & నెలవారీ ఆర్డర్ (MT)* పంపండి:"
                        : "మీ వద్ద ఉన్న *పశువుల సంఖ్య లేదా ఎకరాల వివరాలను* పంపండి:";
            } else {
                prompt = isDealer
                        ? "Please share your *Shop/Firm Name & expected monthly volume (MT)*:"
                        : "How many *Cows/Buffaloes* (or *Acres* for Organics) do you have?";
            }
            whatsAppClient.sendPayload(textPayload(phone, prompt));
            return;
        }

        if ("WAIT_QUANTITY".equals(session.getStep()) && !rawText.isBlank()) {
            String scale = rawText.trim();
            String assignedDesk = deskRouter.route(session.getDistrict());
            Lead lead = leadRepository.findByPhone(phone).orElseGet(Lead::new);
            lead.setPhone(phone);
            lead.setName(session.getProfileName() != null ? session.getProfileName() : profileName);
            lead.setLanguage(session.getLang().toUpperCase());
            lead.setCustomerType(session.getCustomerType());
            lead.setProduct(session.getProductLabel());
            lead.setDistrict(session.getDistrict());
            lead.setAssignedDesk(assignedDesk);
            lead.setHerdOrAcres(scale);
            lead.setStatus(LeadStatus.NEW);
            lead.setFollowupDue(LocalDate.now(IST).plusDays(properties.followupDays()));
            lead.setFollowupSent(false);
            lead.setFollowupSentAt(null);
            leadRepository.save(lead);

            boolean isTe = "te".equals(session.getLang());
            String confirm = isTe
                    ? "ధన్యవాదాలు *" + lead.getName() + "* గారు!\n\nమీ వివరాలు నమోదు చేయబడ్డాయి:\n• ఉత్పత్తి: " + lead.getProduct() + "\n• ప్రాంతం: " + lead.getDistrict() + "\n• వివరాలు: " + scale + "\n• విభాగం: " + assignedDesk + "\n\nమా ప్రతినిధి త్వరలో మీకు కాల్ చేస్తారు. (మళ్ళీ మెనూ కోసం *Menu* అని పంపండి)"
                    : "Thank you, *" + lead.getName() + "*.\n\nYour inquiry has been logged:\n• Product: " + lead.getProduct() + "\n• Location: " + lead.getDistrict() + "\n• Requirement: " + scale + "\n• Assigned Desk: " + assignedDesk + "\n\nOur regional representative will reach out shortly. (Reply *Menu* anytime to start a new inquiry.)";

            whatsAppClient.sendPayload(textPayload(phone, confirm));

            String repPhone = properties.salesRepPhone();
            if (repPhone != null && !repPhone.isBlank()) {
                String alert = "New Vishva Agrovet Lead (" + assignedDesk + ")\n"
                        + "Name: " + lead.getName() + "\nPhone: " + phone
                        + "\nType: " + lead.getCustomerType() + "\nProduct: " + lead.getProduct()
                        + "\nDistrict: " + lead.getDistrict() + "\nScale: " + scale;
                whatsAppClient.sendPayload(textPayload(repPhone.trim(), alert));
            }

            session.setStep("COMPLETED");
            sessionRepository.save(session);
            return;
        }

        session.setStep("WAIT_PRODUCT");
        sessionRepository.save(session);
        whatsAppClient.sendPayload(buildProductMenu(phone, session.getLang()));
    }

    private void handleFollowupAction(String phone, ChatSession session, String action) {
        leadRepository.findByPhone(phone).ifPresent(lead -> {
            if ("fu_bought".equals(action)) lead.setStatus(LeadStatus.CONVERTED);
            else if ("fu_optout".equals(action)) lead.setStatus(LeadStatus.OPT_OUT);
            else lead.setStatus(LeadStatus.CONTACTED);
            leadRepository.save(lead);
        });

        boolean isTe = "te".equals(session.getLang());
        String msg;
        if ("fu_bought".equals(action)) {
            msg = isTe
                    ? "ధన్యవాదాలు! మీరు NutriRich ఎంచుకున్నందుకు సంతోషం. తదుపరి ఆర్డర్ కోసం ఎప్పుడైనా *Hi* అని పంపండి."
                    : "Thank you for choosing NutriRich! Reply *Hi* anytime when you need your next batch.";
        } else if ("fu_optout".equals(action)) {
            msg = isTe
                    ? "మీరు ఆటోమేటిక్ అప్‌డేట్స్ నిలిపివేశారు. ధన్యవాదాలు."
                    : "You have been unsubscribed from automated follow-up reminders.";
        } else {
            msg = isTe
                    ? "మీ అభ్యర్థన నమోదైంది. మా ప్రాంతీయ సేల్స్ మేనేజర్ త్వరలో కాల్ చేస్తారు."
                    : "Noted. Our Vishva Agrovet regional manager has been notified and will call with today's bulk pricing.";
        }
        whatsAppClient.sendPayload(textPayload(phone, msg));
    }

    private Map<String, Object> textPayload(String to, String body) {
        return Map.of(
                "messaging_product", "whatsapp",
                "to", to,
                "type", "text",
                "text", Map.of("body", body)
        );
    }

    private Map<String, Object> buildLanguageButtons(String to) {
        return Map.of(
                "messaging_product", "whatsapp",
                "to", to,
                "type", "interactive",
                "interactive", Map.of(
                        "type", "button",
                        "body", Map.of("text", "Welcome to *Vishva Agrovet (NutriRich)*.\nదయచేసి మీ భాషను ఎంచుకోండి / Please choose your language:"),
                        "action", Map.of("buttons", List.of(
                                Map.of("type", "reply", "reply", Map.of("id", "lang_en", "title", "English")),
                                Map.of("type", "reply", "reply", Map.of("id", "lang_te", "title", "తెలుగు (Telugu)"))
                        ))
                )
        );
    }

    private Map<String, Object> buildProductMenu(String to, String lang) {
        if ("te".equals(lang)) {
            return Map.of(
                    "messaging_product", "whatsapp",
                    "to", to,
                    "type", "interactive",
                    "interactive", Map.of(
                            "type", "list",
                            "header", Map.of("type", "text", "text", "విశ్వ ఆగ్రోవెట్ (NutriRich)"),
                            "body", Map.of("text", "నమస్కారం! దయచేసి మీకు అవసరమైన విభాగాన్ని ఎంచుకోండి:"),
                            "footer", Map.of("text", "నిజామాబాద్ & హైదరాబాద్ ప్లాంట్"),
                            "action", Map.of(
                                    "button", "విభాగాలు చూడండి",
                                    "sections", List.of(Map.of(
                                            "title", "NutriRich ఉత్పత్తులు & డీలర్‌షిప్",
                                            "rows", List.of(
                                                    Map.of("id", "prod_silage", "title", "NutriRich సైలేజ్", "description", "100 kg & 400 kg బేల్స్ (18 నెలల నిల్వ)"),
                                                    Map.of("id", "prod_tmr", "title", "NutriRich TMR దాణా", "description", "ప్రీమియం 19% & గోల్డ్ 14% ప్రోటీన్ (50 kg)"),
                                                    Map.of("id", "prod_organics", "title", "NutriRich ఆర్గానిక్స్", "description", "వరి, పసుపు పంటల కోసం సేంద్రీయ ఎరువు"),
                                                    Map.of("id", "type_dealer", "title", "డీలర్‌గా చేరండి", "description", "200+ డీలర్ల నెట్‌వర్క్‌లో భాగస్వామి అవ్వండి"),
                                                    Map.of("id", "talk_sales", "title", "సేల్స్ కాల్ బ్యాక్", "description", "నేరుగా సేల్స్ ప్రతినిధితో మాట్లాడండి")
                                            )
                                    ))
                            )
                    )
            );
        }
        return Map.of(
                "messaging_product", "whatsapp",
                "to", to,
                "type", "interactive",
                "interactive", Map.of(
                        "type", "list",
                        "header", Map.of("type", "text", "text", "Vishva Agrovet (NutriRich)"),
                        "body", Map.of("text", "Welcome! Please select a product or dealership option below:"),
                        "footer", Map.of("text", "Nizamabad Plant & Hyderabad Office"),
                        "action", Map.of(
                                "button", "View Options",
                                "sections", List.of(Map.of(
                                        "title", "NutriRich Products & Dealership",
                                        "rows", List.of(
                                                Map.of("id", "prod_silage", "title", "NutriRich Silage", "description", "100 kg & 400 kg round bales (18-mo shelf life)"),
                                                Map.of("id", "prod_tmr", "title", "NutriRich TMR Feed", "description", "TMR Premium (19% protein) & Gold (14%)"),
                                                Map.of("id", "prod_organics", "title", "NutriRich Organics", "description", "Enriched organic manure for paddy & turmeric"),
                                                Map.of("id", "type_dealer", "title", "Become a Dealer", "description", "Join our 200+ Telangana & AP dealer network"),
                                                Map.of("id", "talk_sales", "title", "Talk to Sales Team", "description", "Request an instant callback")
                                        )
                                ))
                        )
                )
        );
    }
}
