package br.com.confirmia.assistente.conversas;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.Perfil;

/**
 * O jid do dono da instalação PESSOAL ({@code MEU_NUMERO}), que a Central usa para saber com quem fala ({@code DestinoDaRotina},
 * {@code PermissaoDaCentral}). No ATENDIMENTO não há dono; no PESSOAL sem a variável a aplicação sobe e o jid é nulo (spec 06, D5).
 * Veio da classe do histórico do Python v1, que saiu (spec F1a, D4).
 */
@Component
public class MeuNumero {

	private static final Logger log = LoggerFactory.getLogger(MeuNumero.class);

	private final @Nullable String numero;

	MeuNumero(Perfil perfil, @Value("${assistente.meu-numero:}") @Nullable String meuNumero) {
		String limpo = meuNumero == null ? "" : meuNumero.strip();
		this.numero = perfil.atendimento() || limpo.isEmpty() ? null : limpo;
		if (!perfil.atendimento() && limpo.isEmpty()) {
			log.warn("MEU_NUMERO não está definido: a Central não sabe qual é a conversa do dono");
		}
	}

	/** O jid do dono (MEU_JID); null no ATENDIMENTO e no PESSOAL sem MEU_NUMERO. */
	public @Nullable String meuJid() {
		return numero == null ? null : numero + "@s.whatsapp.net";
	}
}
