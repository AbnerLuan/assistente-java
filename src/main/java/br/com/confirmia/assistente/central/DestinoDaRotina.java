package br.com.confirmia.assistente.central;

import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.LinhaSemCliente;
import br.com.confirmia.assistente.agentes.DadosDaConversa;
import br.com.confirmia.assistente.base.banco.BooleanoDoBanco;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.conversas.MeuNumero;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.config.SoNoPerfil;

/**
 * Para onde as rotinas da Central enviam (central.py:1093-1137): só a conversa do dono da Central no número principal (garantias 3
 * e 8), recalculada a cada volta. Cada motivo de recusa vai ao log no máximo uma vez por hora, pelo {@link Monotonico}.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
class DestinoDaRotina {

	private static final Logger log = LoggerFactory.getLogger(DestinoDaRotina.class);
	private static final long AVISO_A_CADA_NANOS = 3600L * 1_000_000_000L;

	/** O número principal e a conversa do dono da Central. */
	record Destino(NumeroDoCanal numero, DadosDaConversa conversa) {
	}

	private final ConfigDaCentral config;
	private final JdbcClient jdbc;
	private final MeuNumero meuNumero;
	private final FerramentasDaCentral ferramentas;
	private final Monotonico monotonico;
	/** Memória do processo: o último aviso de cada motivo. */
	private final Map<String, Long> ultimoAviso = new HashMap<>();

	DestinoDaRotina(ConfigDaCentral config, JdbcClient jdbc, MeuNumero meuNumero, FerramentasDaCentral ferramentas,
			Monotonico monotonico) {
		this.config = config;
		this.jdbc = jdbc;
		this.meuNumero = meuNumero;
		this.ferramentas = ferramentas;
		this.monotonico = monotonico;
	}

	boolean configurado() {
		return !config.url().isEmpty() && !config.token().isEmpty() && !config.numero().isEmpty();
	}

	/** {@code _avisar_de_hora_em_hora}: a mensagem já pronta. */
	void avisarDeHoraEmHora(String motivo, String mensagem) {
		long agora = monotonico.nanos();
		boolean avisar;
		synchronized (ultimoAviso) {
			Long ultimo = ultimoAviso.get(motivo);
			avisar = ultimo == null || agora - ultimo >= AVISO_A_CADA_NANOS;
			if (avisar) {
				ultimoAviso.put(motivo, agora);
			}
		}
		if (avisar) {
			log.warn(mensagem);
		}
	}

	/** O destino se der para enviar agora; senão null, com o motivo no log. */
	Destino destino() {
		if (!configurado()) {
			avisarDeHoraEmHora("configuracao",
					"Lembretes da Central desligados: faltam CENTRAL_URL, CENTRAL_TOKEN ou CENTRAL_NUMERO");
			return null;
		}
		String dono = ConfigDaCentral.jidDoDono(config.numero(), meuNumero.meuJid());
		if (dono == null) {
			avisarDeHoraEmHora("numero", "Lembretes da Central não enviados: CENTRAL_NUMERO inválido");
			return null;
		}
		NumeroDoCanal numero = jdbc.sql("SELECT id, instancia, telefone, bot_lid, ativo, status FROM numero WHERE principal")
				.query((rs, i) -> new NumeroDoCanal(rs.getLong("id"), rs.getString("instancia"), rs.getString("telefone"),
						rs.getString("bot_lid"), rs.getBoolean("ativo"), rs.getString("status")))
				.optional().orElse(null);
		if (numero == null || !numero.ativo() || "desconectado".equals(numero.status())) {
			avisarDeHoraEmHora("principal",
					"Lembretes da Central esperando: o número principal não existe, está inativo ou desconectado");
			return null;
		}
		var linha = jdbc.sql("SELECT * FROM conversa WHERE numero_id = ? AND jid = ?").params(numero.id(), dono).query(LinhaSemCliente::comoListOfRows).list()
				.stream().findFirst().orElse(null);
		DadosDaConversa conversa = null;
		boolean autorizada = false;
		if (linha != null) {
			Object destinoId = linha.get("destino_id");
			Object responder = linha.get("responder_sempre");
			conversa = new DadosDaConversa(((Number) linha.get("id")).longValue(), (String) linha.get("jid"),
					(String) linha.get("tipo_jid"), (String) linha.get("apelido"),
					BooleanoDoBanco.de(responder), (String) linha.get("resumo"), (String) linha.get("criada_em"),
					(String) linha.get("destino_tipo"), destinoId instanceof Number n ? n.longValue() : null);
			autorizada = BooleanoDoBanco.de(linha.get("autorizada"));
		}
		if (conversa == null || !autorizada || !ferramentas.conversaPermitida(conversa)) {
			avisarDeHoraEmHora("conversa",
					"Lembretes da Central não enviados: a conversa do dono da Central não existe ou não está autorizada");
			return null;
		}
		return new Destino(numero, conversa);
	}
}
