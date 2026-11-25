package br.com.confirmia.assistente.logs;

import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.logs.infra.RepositorioDeLogs;

/** O log_servidor no expurgo diário (spec 23b, D2). */
@Component
@Order(40)
class ExpurgoDosLogs implements ParteDoExpurgo {

	private final RepositorioDeLogs logs;

	ExpurgoDosLogs(RepositorioDeLogs logs) {
		this.logs = logs;
	}

	@Override
	public Optional<String> expurgar() {
		int antigos = logs.expurgar();
		return antigos > 0 ? Optional.of("Expurgo: " + antigos + " registro(s) de log antigos apagados") : Optional.empty();
	}

	@Override
	public boolean global() {
		return true;
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha no expurgo diário dos logs do servidor";
	}
}
