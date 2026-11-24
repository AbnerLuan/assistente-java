package br.com.confirmia.assistente.webhook;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** A configuração do transcritor lateral: a URL ({@code assistente.transcritor.url}) e o prazo total de cada transcrição. */
@ConfigurationProperties("assistente.transcritor")
record TranscritorProperties(@DefaultValue("") String url, @DefaultValue("180s") Duration timeout) {
}
