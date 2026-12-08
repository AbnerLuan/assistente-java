package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.sql.Types;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * As seis etapas da ativação de um cliente novo (spec X, lote 2, DXL2.1). Quatro saem dos fatos (cadastro aprovado, WhatsApp conectado, primeira semana acompanhada, IA
 * respondendo); duas a equipe marca ({@code servicos_conferidos} e {@code conversa_de_ativacao}, esta com data e hora opcionais), na tabela {@code ativacao_etapa} (V51). O cliente
 * só lê; quem grava é a rota da equipe, de dentro do cliente (caminho explícito da F4).
 */
@Component
@NoPerfilAtendimento
public class EtapasDaAtivacao {

	public static final String CADASTRO = "cadastro_aprovado";
	public static final String SERVICOS = "servicos_conferidos";
	public static final String CONVERSA = "conversa_de_ativacao";
	public static final String WHATSAPP = "whatsapp_conectado";
	public static final String ACOMPANHADA = "primeira_semana_acompanhada";
	public static final String IA = "ia_respondendo";

	public static final String FALTA = "falta";
	public static final String ANDAMENTO = "andamento";
	public static final String FEITO = "feito";

	/** As duas que a equipe marca (as outras quatro se calculam). */
	public static final List<String> MANUAIS = List.of(SERVICOS, CONVERSA);
	public static final List<String> ESTADOS = List.of(FALTA, ANDAMENTO, FEITO);

	/** Uma etapa da lista; {@code marcadaPara} só na conversa de ativação, quando a equipe combinou data e hora. */
	@JsonPropertyOrder({"etapa", "estado", "marcada_para"})
	public record Etapa(String etapa, String estado,
			@JsonProperty("marcada_para") @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable OffsetDateTime marcadaPara) {
	}

	private record Numero(String status, String modo, boolean principal) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	EtapasDaAtivacao(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** As seis etapas do cliente do contexto (o painel dele). Cliente "ativo" é o cadastro aprovado; o painel só abre para ele. */
	public List<Etapa> doClienteAtual() {
		boolean ativo = jdbc.sql("SELECT situacao FROM cliente WHERE id = ?").param(ContextoDoCliente.exigir().valor()).query(String.class).optional()
				.map("ativo"::equals).orElse(false);
		return montar(ativo);
	}

	/** As seis etapas de um cliente, lidas pela equipe de dentro dele (a ficha). {@code aprovado}: o cadastro tem {@code aprovado_em} e o cliente está ativo. */
	public List<Etapa> doCliente(long clienteId, boolean aprovado) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId), () -> montar(aprovado)));
	}

	/** A ativação terminou: a IA responde em algum número (etapa 6). */
	public static boolean concluida(List<Etapa> etapas) {
		return etapas.stream().anyMatch(e -> IA.equals(e.etapa()) && FEITO.equals(e.estado()));
	}

	/**
	 * A equipe marca uma das duas etapas manuais. {@code marcadaPara} só vale na conversa de ativação (a rota já recusou nas outras). {@code false} se o cliente não existe.
	 * Idempotente: repetir grava o mesmo estado.
	 */
	public boolean marcar(long clienteId, String etapa, String estado, @Nullable OffsetDateTime marcadaPara, long membroId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId), () -> {
			boolean existe = jdbc.sql("SELECT EXISTS (SELECT 1 FROM cliente WHERE id = ?)").param(clienteId).query(Boolean.class).single();
			if (!existe) {
				return false;
			}
			jdbc.sql("INSERT INTO ativacao_etapa (etapa, estado, marcada_para, atualizado_em, atualizado_por) VALUES (?, ?, ?, ?, ?) "
					+ "ON CONFLICT (tenant_id, etapa) DO UPDATE SET estado = EXCLUDED.estado, "
			// Sem data nova, a combinada continua; "falta" (desfazer) é o que apaga a data
					+ "marcada_para = CASE WHEN EXCLUDED.estado = 'falta' THEN NULL ELSE COALESCE(EXCLUDED.marcada_para, ativacao_etapa.marcada_para) END, "
					+ "atualizado_em = EXCLUDED.atualizado_em, atualizado_por = EXCLUDED.atualizado_por")
					.param(1, etapa).param(2, estado).param(3, marcadaPara, Types.TIMESTAMP_WITH_TIMEZONE).param(4, OffsetDateTime.now(relogio))
					.param(5, membroId).update();
			return true;
		}));
	}

	private List<Etapa> montar(boolean aprovado) {
		var marcadas = new java.util.HashMap<String, Etapa>();
		jdbc.sql("SELECT etapa, estado, marcada_para FROM ativacao_etapa")
				.query((rs, i) -> new Etapa(rs.getString("etapa"), rs.getString("estado"), rs.getObject("marcada_para", OffsetDateTime.class)))
				.list().forEach(e -> marcadas.put(e.etapa(), e));
		List<Numero> numeros = jdbc.sql("SELECT n.status, coalesce(c.modo, 'desligado') AS modo, n.principal FROM numero n "
				+ "LEFT JOIN atendimento_config c ON c.numero_id = n.id WHERE n.ativo ORDER BY n.principal DESC, n.id")
				.query((rs, i) -> new Numero(rs.getString("status"), rs.getString("modo"), rs.getBoolean("principal"))).list();
		boolean conectado = numeros.stream().anyMatch(n -> "conectado".equals(n.status()));
		// As etapas 5 e 6 olham só o modo, não a conexão: uma conta que já tem a IA respondendo e cujo número cai por um tempo não volta ao "estamos configurando"
		boolean iaResponde = numeros.stream().anyMatch(n -> respondeComIa(n.modo()));
		Numero principal = numeros.isEmpty() ? null : numeros.getFirst();
		String acompanhada = FALTA;
		if (principal != null) {
			acompanhada = "sombra".equals(principal.modo()) ? ANDAMENTO : respondeComIa(principal.modo()) ? FEITO : FALTA;
		}
		var saida = new ArrayList<Etapa>();
		saida.add(new Etapa(CADASTRO, aprovado ? FEITO : FALTA, null));
		saida.add(manual(marcadas, SERVICOS));
		saida.add(manual(marcadas, CONVERSA));
		saida.add(new Etapa(WHATSAPP, conectado ? FEITO : FALTA, null));
		saida.add(new Etapa(ACOMPANHADA, acompanhada, null));
		saida.add(new Etapa(IA, iaResponde ? FEITO : FALTA, null));
		return List.copyOf(saida);
	}

	private static Etapa manual(Map<String, Etapa> marcadas, String etapa) {
		return marcadas.getOrDefault(etapa, new Etapa(etapa, FALTA, null));
	}

	private static boolean respondeComIa(String modo) {
		return !"desligado".equals(modo) && !"sombra".equals(modo);
	}
}
