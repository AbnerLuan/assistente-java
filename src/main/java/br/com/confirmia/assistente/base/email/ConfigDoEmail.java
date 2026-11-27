package br.com.confirmia.assistente.base.email;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * O carteiro da instalação (spec C, C2, D17): {@code assistente.email.provedor=resend} (o padrão) com {@code EMAIL_API_KEY}, ou o {@link CarteiroDesligado}. Sem a chave,
 * ou com outro provedor, nada sai e a subida não cai. O segredo é genérico ({@code EMAIL_API_KEY}, não {@code RESEND_API_KEY}): trocar de provedor não muda o {@code .env}.
 */
@Configuration
class ConfigDoEmail {

	@Bean
	CarteiroDeEmail carteiroDeEmail(Segredos segredos, @Value("${assistente.email.provedor:resend}") String provedor,
			@Value("${assistente.email.url:https://api.resend.com}") String url,
			@Value("${assistente.email.remetente:Deu Retorno <nao-responda@deuretorno.com.br>}") String remetente,
			@Value("${assistente.email.responder-para:}") String responderPara, @Value("${assistente.email.prazo:5s}") Duration prazo) {
		String chave = segredos.emailApiKey() == null ? "" : PythonTexto.strip(segredos.emailApiKey());
		if (chave.isEmpty() || !"resend".equals(PythonTexto.strip(provedor))) {
			return new CarteiroDesligado();
		}
		return new CarteiroResend(url, chave, remetente, responderPara, prazo);
	}
}
