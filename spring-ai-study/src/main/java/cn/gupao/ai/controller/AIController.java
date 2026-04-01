package cn.gupao.ai.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

@RestController
public class AIController {
    private final ChatClient client;

    public AIController(ChatClient.Builder builder) {
        client = builder.build();
    }

    @RequestMapping("/ai/{message}")
    public Flux<String> sendMessage(@PathVariable String message, HttpServletResponse response) {
        response.setContentType("text/html;charset=UTF-8");
//        return client.prompt(message).call().content();
       return client.prompt(message+"/no_think").stream().content();
    }

}
