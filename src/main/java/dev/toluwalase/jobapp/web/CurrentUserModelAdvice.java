package dev.toluwalase.jobapp.web;

import java.security.Principal;

import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Exposes the signed-in user's name and admin flag to every Thymeleaf view,
 * so templates don't need to reach into the HTTP session.
 */
@ControllerAdvice
public class CurrentUserModelAdvice {

    @ModelAttribute("currentUsername")
    public String currentUsername(Principal principal) {
        return (principal != null) ? principal.getName() : null;
    }

    @ModelAttribute("isAdmin")
    public boolean isAdmin(HttpServletRequest request) {
        return request.isUserInRole("ADMIN");
    }
}
