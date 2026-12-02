package br.com.confirmia.assistente.atendimento.agenda;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.TelefoneRecusado;

/**
 * Por onde sai a confirmação ou o lembrete de um compromisso (AG5, DG5.7): pelo número e pela conversa do compromisso quando há; sem conversa (marcado pelo painel ou pelo grupo, com
 * telefone), pelo número de menor id apontado para a agenda que esteja ativo e conectado. A conversa é achada pelo telefone (com ou sem o nono dígito) ou criada no envio, como o envio em
 * massa cria, e o compromisso passa a apontar para ela: a resposta cai na conversa certa. O telefone nunca vai a log.
 */
@Component
@NoPerfilAtendimento
class ConversaParaOEnvio {

	private static final Logger log = LoggerFactory.getLogger(ConversaParaOEnvio.class);

	static final String SEM_TELEFONE = "sem_telefone";
	static final String SEM_NUMERO = "sem_numero";
	static final String SEM_WHATSAPP = "sem_whatsapp";
	/** Não é motivo de pulada: a Evolution não respondeu, nada se reserva e a próxima volta tenta de novo. */
	static final String EVOLUTION_FORA = "evolution_fora";
	static final String CONVERSA_INDISPONIVEL = "conversa_indisponivel";
	/** A conversa é de um contato {@code @lid} (sem telefone para a Evolution confirmar): a mensagem ativa não sai (decisão da volta da AG5). */
	static final String LID = "lid";
	/** O telefone do compromisso não é um telefone brasileiro (10 a 13 dígitos): nada é enviado nem a Evolution é consultada. */
	static final String TELEFONE_INVALIDO = "telefone_invalido";

	/** O número que envia e a conversa, se já existe ({@code conversaId} e {@code jid} nulos: ainda a criar, a partir do {@code telefone}). */
	record Alvo(long numeroId, @Nullable Long conversaId, @Nullable String jid, @Nullable String telefone) {
	}

	/** O alvo, ou o motivo de não haver. */
	record Resolvido(@Nullable Alvo alvo, @Nullable String motivo) {

		static Resolvido de(Alvo alvo) {
			return new Resolvido(alvo, null);
		}

		static Resolvido sem(String motivo) {
			return new Resolvido(null, motivo);
		}
	}

	private final JdbcClient jdbc;
	private final NumerosDoAgendador numeros;
	private final EstadoDaConversa estado;
	private final OperacoesDaAgenda operacoes;

	ConversaParaOEnvio(JdbcClient jdbc, NumerosDoAgendador numeros, EstadoDaConversa estado, OperacoesDaAgenda operacoes) {
		this.jdbc = jdbc;
		this.numeros = numeros;
		this.estado = estado;
		this.operacoes = operacoes;
	}

	private record LinhaDaConversa(long id, long numeroId, String jid, String tipoJid) {
	}

	private @Nullable LinhaDaConversa conversa(long conversaId) {
		return primeiro(jdbc.sql("SELECT id, numero_id, jid, tipo_jid FROM conversa WHERE id = ?").param(conversaId)
				.query((rs, i) -> new LinhaDaConversa(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("jid"), rs.getString("tipo_jid"))).list());
	}

	/** O alvo do compromisso, sem criar nada. {@code numerosDaAgenda} são os números apontados para a agenda, por id. */
	Resolvido resolver(Compromisso c, List<Long> numerosDaAgenda) {
		Long daConversa = c.conversaId();
		if (daConversa != null) {
			LinhaDaConversa linha = conversa(daConversa);
			if (linha == null || !"individual".equals(linha.tipoJid())) {
				return Resolvido.sem(CONVERSA_INDISPONIVEL);
			}
			if (linha.jid().endsWith("@lid")) {
				return Resolvido.sem(LID);
			}
			if (!numerosDaAgenda.contains(linha.numeroId()) || !numeros.existe(linha.numeroId())) {
				// A conversa é de um número removido ou que não aponta mais para a agenda: nunca sai por outro, e o compromisso fica pulado.
				// Número parado ou desconectado é temporário: o alvo segue sendo ele, e a volta dele nem começa (nada é gravado)
				return Resolvido.sem(SEM_NUMERO);
			}
			return Resolvido.de(new Alvo(linha.numeroId(), linha.id(), linha.jid(), c.contatoTelefone()));
		}
		String bruto = c.contatoTelefone();
		if (bruto == null || bruto.isBlank()) {
			return Resolvido.sem(SEM_TELEFONE);
		}
		String telefone = telefoneE164(bruto);
		if (telefone == null) {
			return Resolvido.sem(TELEFONE_INVALIDO);
		}
		for (long numeroId : numerosDaAgenda) {
			if (!numeros.parado(numeroId)) {
				return Resolvido.de(new Alvo(numeroId, null, null, telefone));
			}
		}
		return Resolvido.sem(SEM_NUMERO);
	}

	/**
	 * O telefone em E.164 brasileiro, só dígitos: 10 ou 11 dígitos (DDD e número) ganham o 55; 12 ou 13 começando por 55 ficam como estão; qualquer outra forma é inválida (nulo). Sem isso um
	 * telefone sem o DDI iria à Evolution como de outro país.
	 */
	static @Nullable String telefoneE164(String bruto) {
		String digitos = bruto.replaceAll("\\D", "");
		int n = digitos.length();
		if (n == 10 || n == 11) {
			return "55" + digitos;
		}
		if ((n == 12 || n == 13) && digitos.startsWith("55")) {
			return digitos;
		}
		return null;
	}

	private static <T> @Nullable T primeiro(List<T> lista) {
		return lista.isEmpty() ? null : lista.getFirst();
	}

	/** A instância do número, só para o log da conversa aberta. */
	private @Nullable String instanciaDo(long numeroId) {
		return primeiro(jdbc.sql("SELECT instancia FROM numero WHERE id = ?").param(numeroId).query(String.class).list());
	}

	/** O número que envia o compromisso, sem ler a Evolution (para repartir os compromissos entre os números da agenda): o da conversa, senão o primeiro ativo; sem nenhum, o primeiro da lista. */
	long numeroDe(Compromisso c, List<Long> numerosDaAgenda) {
		var r = resolver(c, numerosDaAgenda);
		if (r.alvo() != null) {
			return r.alvo().numeroId();
		}
		// Sem alvo (o motivo vira "pulada" na volta de quem cuida dele): o primeiro número de pé, para o compromisso não ficar sem dono
		return numerosDaAgenda.stream().filter(n -> !numeros.parado(n)).findFirst().orElse(numerosDaAgenda.getFirst());
	}

	/** A conversa de um telefone no número: a que já existe (qualquer forma do jid), senão a criada depois de a Evolution confirmar o WhatsApp. {@code Resolvido} traz o motivo se não deu. */
	Resolvido garantirConversa(Alvo alvo, Compromisso c) {
		if (alvo.conversaId() != null) {
			return Resolvido.de(alvo);
		}
		String telefone = alvo.telefone();
		if (telefone == null) {
			return Resolvido.sem(SEM_TELEFONE);
		}
		LinhaDaConversa existente = primeiro(jdbc.sql("SELECT id, numero_id, jid, tipo_jid FROM conversa WHERE numero_id = ? AND tipo_jid = 'individual' AND "
				+ ContatosIgnorados.chaveSql("jid") + " = " + ContatosIgnorados.chaveSql("?::text") + " ORDER BY id LIMIT 1").params(alvo.numeroId(), telefone)
				.query((rs, i) -> new LinhaDaConversa(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("jid"), rs.getString("tipo_jid"))).list());
		if (existente != null && existente.jid().endsWith("@lid")) {
			return Resolvido.sem(LID);
		}
		if (existente != null) {
			operacoes.ligarAConversa(c.id(), existente.id());
			return Resolvido.de(new Alvo(alvo.numeroId(), existente.id(), existente.jid(), telefone));
		}
		CanalDoNumero canal = numeros.canal(alvo.numeroId());
		if (canal == null) {
			return Resolvido.sem(SEM_NUMERO);
		}
		String jid;
		try {
			jid = canal.verificarWhatsapp(List.of(telefone)).get(telefone);
		}
		catch (TelefoneRecusado recusado) {
			// 400 ou 422 da Evolution: o telefone é inválido, e isso não é falha do número
			return Resolvido.sem(TELEFONE_INVALIDO);
		}
		catch (RuntimeException falha) {
			// A Evolution fora do ar: nada é criado nem reservado; a próxima volta tenta de novo
			log.warn("Agenda: não consegui verificar o WhatsApp de um compromisso ({})", falha.getClass().getSimpleName());
			return Resolvido.sem(EVOLUTION_FORA);
		}
		if (jid == null || jid.isEmpty()) {
			return Resolvido.sem(SEM_WHATSAPP);
		}
		var aberta = estado.abrirConversa(alvo.numeroId(), Objects.requireNonNullElse(instanciaDo(alvo.numeroId()), ""), jid, c.contatoNome());
		operacoes.ligarAConversa(c.id(), aberta.id());
		return Resolvido.de(new Alvo(alvo.numeroId(), aberta.id(), jid, telefone));
	}
}
