package br.com.confirmia.assistente.webhook;

import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.webhook.infra.BancoDoWebhook;

/** A parte do webhook no expurgo diário (spec 23b, D2): o dedupe de eventos e de envios. Sempre loga o resultado, mesmo zerado. */
@Component
@Order(10)
class ExpurgoDoWebhook implements ParteDoExpurgo {

	private final BancoDoWebhook banco;

	ExpurgoDoWebhook(BancoDoWebhook banco) {
		this.banco = banco;
	}

	@Override
	public Optional<String> expurgar() {
		var apagados = banco.expurgarDedupe();
		return Optional.of("Expurgo: " + apagados.eventos() + " evento(s) do webhook e " + apagados.envios() + " envio(s) antigos apagados");
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha no expurgo diário";
	}
}
