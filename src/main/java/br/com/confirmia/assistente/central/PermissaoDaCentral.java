package br.com.confirmia.assistente.central;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.DadosDaConversa;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.conversas.HistoricoMigrado;

/**
 * Em que conversa as ferramentas da Central valem: individual, do dono da Central (CENTRAL_NUMERO, ou o número do próprio bot se
 * estiver vazio) e no número principal (garantia 6). Configuração errada recusa todas as conversas, nunca aceita qualquer uma.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
class PermissaoDaCentral {

	private final ConfigDaCentral config;
	private final JdbcClient jdbc;
	private final HistoricoMigrado historico;

	PermissaoDaCentral(ConfigDaCentral config, JdbcClient jdbc, HistoricoMigrado historico) {
		this.config = config;
		this.jdbc = jdbc;
		this.historico = historico;
	}

	/** Individual, do dono, no número principal. */
	boolean conversaPermitida(DadosDaConversa conversa) {
		String dono = jidDoDono();
		return dono != null && "individual".equals(conversa.tipoJid()) && dono.equals(conversa.jid()) && noNumeroPrincipal(conversa);
	}

	/** Recusa com a mensagem que volta ao modelo, na ordem: número inválido, conversa de outro, Central sem configuração. */
	void conferir(DadosDaConversa conversa) {
		String dono = jidDoDono();
		if (dono == null) {
			// Nunca cai para aceitar qualquer conversa: configuração errada recusa todas
			throw new ErroCentral("CENTRAL_NUMERO inválido: a integração com a Central está bloqueada até ser corrigido.");
		}
		if (!dono.equals(conversa.jid()) || !noNumeroPrincipal(conversa)) {
			throw new ErroCentral(
					"A integração com a Central só funciona na conversa do dono da Central; aqui ela não pode ser usada.");
		}
		if (!config.configurada()) {
			throw new ErroCentral("A integração com a Central não está configurada (faltam CENTRAL_URL e CENTRAL_TOKEN).");
		}
	}

	private @Nullable String jidDoDono() {
		return ConfigDaCentral.jidDoDono(config.numero(), historico.meuJid());
	}

	/** O número da conversa é o principal ({@code numero WHERE principal = 1}), lido a cada chamada. */
	private boolean noNumeroPrincipal(DadosDaConversa conversa) {
		Long principal = jdbc.sql("SELECT id FROM numero WHERE principal = 1").query(Long.class).optional().orElse(null);
		if (principal == null) {
			return false;
		}
		Long doNumero = jdbc.sql("SELECT numero_id FROM conversa WHERE id = ?").param(conversa.id()).query(Long.class).optional()
				.orElse(null);
		return principal.equals(doNumero);
	}
}
