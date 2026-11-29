package br.com.confirmia.assistente.base.termos;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * A tabela {@code aceite} do cliente do contexto (spec C, C1, D8): o RLS devolve só os do cliente da conexão e a aplicação só lê e insere (o histórico não se
 * apaga nem se corrige). Quem chama liga o cliente; o hash gravado é o do texto da versão aceita, calculado aqui, nunca o que o cliente mandou.
 */
@Component
public class RegistroDeAceites {

	public static final String CADASTRO = "cadastro";
	public static final String PAINEL = "painel";
	public static final String MANUAL = "manual";
	private static final int LIMITE_DO_AGENTE = 300;
	private static final int LIMITE_DA_EVIDENCIA = 500;

	/** Um aceite gravado, como o cliente o vê (sem o hash nem o IP). */
	public record Aceite(String documento, String versao, String aceitoEm, String origem) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final DocumentosVigentes termos;

	RegistroDeAceites(JdbcClient jdbc, Clock relogio, DocumentosVigentes termos) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.termos = termos;
	}

	/** O resultado de {@link #gravar}: se o documento e a versão existem e, se esta chamada criou a linha, o id dela (vazio quando o aceite já existia). */
	public record Gravacao(boolean valido, java.util.OptionalLong idNovo) {
	}

	/**
	 * Grava o aceite de uma versão que existe no repositório; falso se o documento ou a versão não existem. {@code usuarioId}, {@code ip} e {@code agente} são do
	 * pedido (o agente é cortado em 300 caracteres); o mesmo documento na mesma versão não grava linha nova (idempotente, também na corrida: índice único) e devolve sucesso; {@code evidencia} e {@code registradoPor} só no aceite manual da equipe.
	 */
	public boolean registrar(String documento, String versao, String origem, @Nullable Long usuarioId, @Nullable String ip, @Nullable String agente,
			@Nullable String evidencia, @Nullable Long registradoPor) {
		return gravar(documento, versao, origem, usuarioId, ip, agente, evidencia, registradoPor).valido();
	}

	/** O mesmo que {@link #registrar}, devolvendo também o id da linha criada: só uma linha nova justifica a confirmação por e-mail (spec J, D2). */
	public Gravacao gravar(String documento, String versao, String origem, @Nullable Long usuarioId, @Nullable String ip, @Nullable String agente,
			@Nullable String evidencia, @Nullable Long registradoPor) {
		String hash = termos.sha256(documento, versao).orElse(null);
		if (hash == null) {
			return new Gravacao(false, java.util.OptionalLong.empty());
		}
		// O aceite manual é registrado pela equipe a partir de uma conversa (a evidência): o IP e o agente seriam os da equipe, não de quem aceitou
		boolean manual = MANUAL.equals(origem);
		ip = manual ? null : ip;
		agente = manual ? null : agente;
		Long id = jdbc.sql("INSERT INTO aceite (usuario_id, documento, versao, sha256, aceito_em, ip, agente, origem, evidencia, registrado_por) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING RETURNING id")
				.params(java.util.Arrays.asList(usuarioId, documento, versao, hash, OffsetDateTime.now(relogio), ip, cortar(agente, LIMITE_DO_AGENTE), origem,
						cortar(evidencia, LIMITE_DA_EVIDENCIA), registradoPor))
				.query(Long.class).optional().orElse(null);
		return new Gravacao(true, id == null ? java.util.OptionalLong.empty() : java.util.OptionalLong.of(id));
	}

	/** Os aceites do cliente do contexto, do mais antigo ao mais novo. */
	public List<Aceite> doCliente() {
		return jdbc.sql("SELECT documento, versao, aceito_em, origem FROM aceite ORDER BY aceito_em, id")
				.query((rs, i) -> new Aceite(rs.getString("documento"), rs.getString("versao"), rs.getString("aceito_em"), rs.getString("origem"))).list();
	}

	/** O cliente já aceitou a versão vigente deste documento? */
	public boolean aceitouAVigente(String documento) {
		return termos.vigente(documento)
				.map(vigente -> jdbc.sql("SELECT EXISTS (SELECT 1 FROM aceite WHERE documento = ? AND versao = ?)").params(documento, vigente.versao())
						.query(Boolean.class).single())
				.orElse(false);
	}

	/**
	 * O documento está em dia para este cliente? Sim se ele aceitou a versão vigente, ou se aceitou uma versão anterior e a vigente não exige novo aceite
	 * ({@code exige_novo_aceite: false} no manifesto): a mesma regra de {@code ContaDoCliente}. Quem nunca aceitou nenhuma versão não está em dia.
	 */
	public boolean emDia(String documento) {
		return termos.vigente(documento).map(vigente -> {
			if (aceitouAVigente(documento)) {
				return true;
			}
			return !vigente.exigeNovoAceite()
					&& jdbc.sql("SELECT EXISTS (SELECT 1 FROM aceite WHERE documento = ?)").param(documento).query(Boolean.class).single();
		}).orElse(false);
	}

	private static @Nullable String cortar(@Nullable String texto, int limite) {
		if (texto == null) {
			return null;
		}
		int pontos = texto.codePointCount(0, texto.length());
		return pontos <= limite ? texto : texto.substring(0, texto.offsetByCodePoints(0, limite));
	}
}
