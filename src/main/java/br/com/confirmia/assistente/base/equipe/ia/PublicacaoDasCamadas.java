package br.com.confirmia.assistente.base.equipe.ia;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Publicar uma versão das camadas da IA (spec I1; as rotas, o papel de administrador e o rascunho são da I2). Cada publicação é uma linha nova: nada se apaga nem se
 * edita (a aplicação só tem SELECT e INSERT nas tabelas de versão), e "voltar para a versão N" é publicar uma versão nova com o texto da N. O número da versão é
 * {@code max + 1} no próprio INSERT; duas publicações ao mesmo tempo disputam a chave e uma delas recebe 409. Roda na camada da equipe.
 */
@Component
@NoPerfilAtendimento
public class PublicacaoDasCamadas {

	private static final Pattern SEGMENTO = Pattern.compile("[a-z0-9_]{1,40}");
	/** Um texto de regra com mais que isto não cabe no contexto com folga. */
	public static final int MAX_TEXTO = 20_000;

	private final JdbcClient jdbc;
	private final Clock relogio;

	PublicacaoDasCamadas(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	private static String exigir(@Nullable String valor, String campo) {
		if (valor == null || valor.isBlank()) {
			throw new ErroHttp(422, campo + "_obrigatorio");
		}
		if (valor.length() > MAX_TEXTO) {
			throw new ErroHttp(422, campo + "_longo_demais");
		}
		return valor.strip();
	}

	/** Publica o texto como a próxima versão das regras fixas e devolve o número dela. */
	public int publicarRegrasFixas(@Nullable String texto, @Nullable String motivo, long membroId) {
		return publicarRegrasFixas(texto, motivo, membroId, null);
	}

	/**
	 * O mesmo, só se a versão mais nova ainda é {@code baseVersao} (a conferência é do próprio INSERT, atômica: duas publicações sobre a mesma base, a segunda recebe 409
	 * {@code versao_mudou}). Apaga o rascunho da camada depois de publicar.
	 */
	public int publicarRegrasFixas(@Nullable String texto, @Nullable String motivo, long membroId, @Nullable Integer baseVersao) {
		String limpo = exigir(texto, "texto");
		String porque = exigir(motivo, "motivo");
		return naCamada(() -> {
			int nova = jdbc.sql("INSERT INTO equipe.ia_regras_fixas_versao (versao, texto, publicado_em, publicado_por, motivo) "
					+ "SELECT coalesce(max(versao), 0) + 1, ?, ?, ?, ? FROM equipe.ia_regras_fixas_versao "
					+ "HAVING (?::int IS NULL OR coalesce(max(versao), 0) = ?::int) RETURNING versao")
					.params(java.util.Arrays.<@Nullable Object>asList(limpo, OffsetDateTime.now(relogio), membroId, porque, baseVersao, baseVersao))
					.query(Integer.class).optional().orElseThrow(() -> new ErroHttp(409, "versao_mudou"));
			jdbc.sql("DELETE FROM equipe.ia_rascunho WHERE camada = 'regras_fixas'").update();
			return nova;
		});
	}

	/** Publica o texto como a próxima versão das regras da agenda (AG4, DG4.9); mesma regra da base: atômico, 409 {@code versao_mudou}, apaga o rascunho. */
	public int publicarRegrasDaAgenda(@Nullable String texto, @Nullable String motivo, long membroId, @Nullable Integer baseVersao) {
		String limpo = exigir(texto, "texto");
		String porque = exigir(motivo, "motivo");
		return naCamada(() -> {
			int nova = jdbc.sql("INSERT INTO equipe.ia_regras_da_agenda_versao (versao, texto, publicado_em, publicado_por, motivo) "
					+ "SELECT coalesce(max(versao), 0) + 1, ?, ?, ?, ? FROM equipe.ia_regras_da_agenda_versao "
					+ "HAVING (?::int IS NULL OR coalesce(max(versao), 0) = ?::int) RETURNING versao")
					.params(java.util.Arrays.<@Nullable Object>asList(limpo, OffsetDateTime.now(relogio), membroId, porque, baseVersao, baseVersao))
					.query(Integer.class).optional().orElseThrow(() -> new ErroHttp(409, "versao_mudou"));
			jdbc.sql("DELETE FROM equipe.ia_rascunho WHERE camada = 'regras_da_agenda'").update();
			return nova;
		});
	}

	/** O que um segmento publica de cada vez: o modelo inteiro (a versão nova repete o que não mudou). */
	public record ModeloParaPublicar(@Nullable String nome, @Nullable String regras, @Nullable String instrucoes, @Nullable String baseSecoes,
			@Nullable String retomadas, @Nullable String mensagemTransferencia, @Nullable String ajustes) {
	}

	/** Publica o modelo como a próxima versão do segmento (a primeira, se o segmento é novo) e devolve o número dela. */
	public int publicarSegmento(String segmento, ModeloParaPublicar modelo, @Nullable String motivo, long membroId) {
		return publicarSegmento(segmento, modelo, motivo, membroId, null);
	}

	/** O mesmo, só se a versão mais nova do segmento ainda é {@code baseVersao} (atômico, 409 {@code versao_mudou}); apaga o rascunho do segmento. */
	public int publicarSegmento(String segmento, ModeloParaPublicar modelo, @Nullable String motivo, long membroId, @Nullable Integer baseVersao) {
		if (!SEGMENTO.matcher(segmento).matches()) {
			throw new ErroHttp(422, "segmento_invalido");
		}
		String porque = exigir(motivo, "motivo");
		String nome = exigir(modelo.nome(), "nome");
		String regras = exigir(modelo.regras(), "regras");
		// Os campos de texto livre podem ser vazios, mas não nulos; os de JSON precisam do tipo certo (o banco recusaria com 500)
		String instrucoes = modelo.instrucoes();
		String mensagem = modelo.mensagemTransferencia();
		if (instrucoes == null) {
			throw new ErroHttp(422, "instrucoes_obrigatorio");
		}
		if (mensagem == null) {
			throw new ErroHttp(422, "mensagem_transferencia_obrigatorio");
		}
		String baseSecoes = json(modelo.baseSecoes(), "base_secoes", true);
		String retomadas = json(modelo.retomadas(), "retomadas", true);
		String ajustes = json(modelo.ajustes(), "ajustes", false);
		return naCamada(() -> {
			int nova = jdbc.sql("INSERT INTO equipe.ia_modelo_segmento_versao (segmento, versao, nome, regras, instrucoes, base_secoes, retomadas, "
					+ "mensagem_transferencia, ajustes, publicado_em, publicado_por, motivo) "
					+ "SELECT ?, coalesce(max(versao), 0) + 1, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?::jsonb, ?, ?, ? FROM equipe.ia_modelo_segmento_versao WHERE segmento = ? "
					+ "HAVING (?::int IS NULL OR coalesce(max(versao), 0) = ?::int) RETURNING versao")
					.params(java.util.Arrays.<@Nullable Object>asList(segmento, nome, regras, instrucoes, baseSecoes, retomadas, mensagem, ajustes,
							OffsetDateTime.now(relogio), membroId, porque, segmento, baseVersao, baseVersao))
					.query(Integer.class).optional().orElseThrow(() -> new ErroHttp(409, "versao_mudou"));
			jdbc.sql("DELETE FROM equipe.ia_rascunho WHERE camada = ?").param("segmento:" + segmento).update();
			return nova;
		});
	}

	private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

	/** O JSON do campo: lista ({@code lista}) ou objeto; nulo ou inválido ou de outro tipo é 422 com o nome do campo. */
	private static String json(@Nullable String texto, String campo, boolean lista) {
		if (texto == null) {
			throw new ErroHttp(422, campo + "_obrigatorio");
		}
		try {
			var no = JSON.readTree(texto);
			if (lista ? !no.isArray() : !no.isObject()) {
				throw new ErroHttp(422, campo + "_invalido");
			}
		}
		catch (tools.jackson.core.JacksonException invalido) {
			throw new ErroHttp(422, campo + "_invalido");
		}
		return texto;
	}

	private <T> T naCamada(java.util.concurrent.Callable<T> operacao) {
		try {
			return ContextoDoCliente.naCamadaDaEquipe(operacao);
		}
		catch (org.springframework.dao.DuplicateKeyException disputa) {
			throw new ErroHttp(409, "versao_em_disputa");
		}
	}
}
