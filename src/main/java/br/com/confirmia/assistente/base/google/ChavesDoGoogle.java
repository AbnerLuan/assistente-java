package br.com.confirmia.assistente.base.google;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.apache.hc.client5.http.classic.methods.ClassicHttpRequests;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;

import br.com.confirmia.assistente.base.http.ClienteHttp;
import jakarta.annotation.PreDestroy;

/**
 * As chaves públicas do Google (a JWKS, spec C, C4, D7) com cache e rotação: o conjunto vale 1 hora; um {@code kid} que ele não conhece (o Google rotacionou) busca de novo, no máximo
 * uma vez por minuto (um {@code id_token} com {@code kid} inventado não faz a aplicação martelar o Google). Com a JWKS fora do ar e sem a chave em cache, a falha é de quem pediu
 * (o login com Google falha; a senha segue valendo). Só chaves RSA entram.
 */
@Component
public class ChavesDoGoogle {

	static final Duration VALIDADE = Duration.ofHours(1);
	static final Duration ESPERA_PARA_RENOVAR = Duration.ofMinutes(1);
	private static final int LIMITE_DA_RESPOSTA = 200_000;

	private final URI endereco;
	private final CloseableHttpClient http;
	private final Clock relogio;
	private final Object trava = new Object();
	private @Nullable JWKSet conjunto;
	private Instant buscadoEm = Instant.MIN;
	private Instant ultimaTentativa = Instant.MIN;

	ChavesDoGoogle(ConfigDoGoogle config, Clock relogio) {
		this.endereco = URI.create(config.jwksUrl());
		this.http = ClienteHttp.criar(config.prazo());
		this.relogio = relogio;
	}

	@PreDestroy
	void fechar() throws IOException {
		http.close();
	}

	/**
	 * A chave RSA com este {@code kid}; {@link FalhaNoGoogle} se o Google não a tem ou não deu para ler a JWKS. A busca HTTP roda fora do lock (que só protege o cache e o marco da última
	 * tentativa): um Google lento não segura quem já tem a chave em cache.
	 */
	public RSAKey chave(String kid) {
		Instant agora = relogio.instant();
		synchronized (trava) {
			RSAKey achada = doCache(kid, agora);
			if (achada != null) {
				return achada;
			}
			// Relógio que andou para trás (a última busca "no futuro") não segura a próxima: só conta a espera de uma busca feita mesmo há menos de um minuto
			if (!agora.isBefore(ultimaTentativa) && Duration.between(ultimaTentativa, agora).compareTo(ESPERA_PARA_RENOVAR) < 0) {
				throw new FalhaNoGoogle("chave do id_token desconhecida (a JWKS foi buscada há pouco)");
			}
			ultimaTentativa = agora;
		}
		JWKSet novo = buscar();
		synchronized (trava) {
			conjunto = novo;
			buscadoEm = agora;
			RSAKey achada = doCache(kid, agora);
			if (achada == null) {
				throw new FalhaNoGoogle("chave do id_token desconhecida");
			}
			return achada;
		}
	}

	private @Nullable RSAKey doCache(String kid, Instant agora) {
		JWKSet atual = conjunto;
		if (atual == null || Duration.between(buscadoEm, agora).compareTo(VALIDADE) >= 0) {
			return null;
		}
		JWK chave = atual.getKeyByKeyId(kid);
		return chave instanceof RSAKey rsa ? rsa : null;
	}

	private JWKSet buscar() {
		try {
			var pedido = ClassicHttpRequests.create("GET", endereco);
			var lida = http.execute(pedido,
					r -> new Object[]{r.getCode(), r.getEntity() == null ? "" : EntityUtils.toString(r.getEntity(), StandardCharsets.UTF_8)});
			int status = (Integer) lida[0];
			String corpo = (String) lida[1];
			if (status != 200 || corpo.length() > LIMITE_DA_RESPOSTA) {
				throw new FalhaNoGoogle("a JWKS do Google respondeu " + status);
			}
			return JWKSet.parse(corpo);
		}
		catch (IOException | java.text.ParseException | RuntimeException erro) {
			if (erro instanceof FalhaNoGoogle falha) {
				throw falha;
			}
			// A mensagem da exceção pode trazer a URL ou parte do corpo: só o tipo vai adiante
			throw new FalhaNoGoogle("não foi possível ler a JWKS do Google (" + erro.getClass().getSimpleName() + ")");
		}
	}
}
