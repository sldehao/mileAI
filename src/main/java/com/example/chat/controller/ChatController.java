package com.example.chat.controller;

import com.example.chat.service.LargeModelClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatController {

    private final LargeModelClient largeModelClient;

    public ChatController(LargeModelClient largeModelClient) {
        this.largeModelClient = largeModelClient;
    }

    @PostMapping("/chat")
    public String chat(@RequestBody String msg) {
        return largeModelClient.chat(msg);
    }
}
