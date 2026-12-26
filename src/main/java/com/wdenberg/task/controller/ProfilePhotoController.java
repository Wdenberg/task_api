package com.wdenberg.task.controller;

import com.wdenberg.task.domain.model.User;
import com.wdenberg.task.service.ProfilePhotoService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.net.URI;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
@RequestMapping(ProfilePhotoController.PATH)
public class ProfilePhotoController {
    static final String PATH = "/api/v1/users/profile/photo";
    private final ProfilePhotoService photos;

    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail invalidPhoto(ResponseStatusException ex) {
        return ProblemDetail.forStatusAndDetail(ex.getStatusCode(), ex.getReason());
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ProblemDetail missingFile() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Envie a imagem no campo \"file\".");
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Void> create(@AuthenticationPrincipal User user, @RequestPart("file") MultipartFile file) {
        return photos.create(user.getId(), file)
                ? ResponseEntity.created(URI.create(PATH)).build()
                : ResponseEntity.status(HttpStatus.CONFLICT).build();
    }

    @GetMapping
    public ResponseEntity<byte[]> get(@AuthenticationPrincipal User user) {
        return photos.find(user.getId())
                .map(photo -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .contentType(MediaType.parseMediaType(photo.mediaType())).body(photo.content()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Void> replace(@AuthenticationPrincipal User user, @RequestPart("file") MultipartFile file) {
        return photos.replace(user.getId(), file)
                ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> delete(@AuthenticationPrincipal User user) {
        return photos.delete(user.getId())
                ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }
}
