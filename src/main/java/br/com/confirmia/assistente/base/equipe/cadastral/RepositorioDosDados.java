package br.com.confirmia.assistente.base.equipe.cadastral;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O SQL dos dados cadastrais (V33). A leitura da versão vigente e a gravação são funções do banco que servem ao PRÓPRIO cliente da conexão (a chave do cliente da conexão) ou à camada da equipe; o
 * histórico e o resto só existem na camada ({@code ContextoDoCliente.naCamadaDaEquipe}), que quem chama abre. Nenhum valor da ficha vai a log.
 */
@Component
@NoPerfilAtendimento
public class RepositorioDosDados {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** O que a gravação respondeu: {@code gravada}, {@code sem_mudanca}, {@code conflito}, {@code bloqueada} ou {@code negada}, e a versão. */
	public record Gravacao(String resultado, int versao) {
	}

	/** Quem grava: {@code cliente} (o usuário) ou {@code equipe} (o membro). */
	public record Autor(String tipo, @Nullable Long id) {

		public static Autor cliente(long usuarioId) {
			return new Autor("cliente", usuarioId);
		}

		public static Autor equipe(long membroId) {
			return new Autor("equipe", membroId);
		}
	}

	/** Uma versão como está guardada. */
	public record Versao(int versao, String criadoEm, String alteradoPorTipo, @Nullable Long alteradoPorId, @Nullable String alteradoPorLogin, String origem,
			Map<String, @Nullable String> dados) {
	}

	/** A versão vigente: {@code versao} 0 e a ficha vazia se nunca houve uma. */
	public record Vigente(int versao, @Nullable String criadoEm, Map<String, @Nullable String> dados, boolean pagamentoConfirmado) {
	}

	private final JdbcClient jdbc;

	RepositorioDosDados(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static Map<String, @Nullable String> dados(JsonNode no) {
		var ficha = new LinkedHashMap<String, @Nullable String>();
		for (String campo : RegrasDosDados.CAMPOS) {
			JsonNode v = no.get(campo);
			ficha.put(campo, v == null || v.isNull() ? null : v.asString());
		}
		return ficha;
	}

	/** A versão vigente do cliente; {@code null} se a função recusa (cliente de outra conexão, fora da camada). */
	public @Nullable Vigente vigente(long clienteId) {
		String json = jdbc.sql("SELECT equipe.dados_cadastrais_do_cliente(?)::text").param(clienteId).query(String.class).optional().orElse(null);
		if (json == null) {
			return null;
		}
		JsonNode no = JSON.readTree(json);
		JsonNode versao = no.get("versao");
		JsonNode criado = no.get("criado_em");
		return new Vigente(versao == null || versao.isNull() ? 0 : versao.asInt(), criado == null || criado.isNull() ? null : criado.asString(), dados(no),
				no.path("pagamento_confirmado").asBoolean(false));
	}

	/** Grava a ficha inteira como a versão seguinte de {@code base} (ver {@code equipe.gravar_dados_cadastrais}). */
	public Gravacao gravar(long clienteId, Map<String, @Nullable String> ficha, int base, Autor autor, OffsetDateTime momento) {
		String json = JSON.writeValueAsString(ficha);
		String resposta = jdbc.sql("SELECT equipe.gravar_dados_cadastrais(?, ?::jsonb, ?, ?, ?, ?)::text")
				.params(Arrays.asList(clienteId, json, base, autor.tipo(), autor.id(), momento))
				.query(String.class).single();
		JsonNode no = JSON.readTree(resposta);
		return new Gravacao(no.get("resultado").asString(), no.path("versao").asInt(0));
	}

	/** O histórico, da versão mais nova para a mais antiga (camada da equipe). */
	public List<Versao> historico(long clienteId) {
		var colunas = String.join(", ", RegrasDosDados.CAMPOS.stream().map(c -> "d." + c).toList());
		return jdbc.sql("SELECT d.versao, d.criado_em::text AS criado_em, d.alterado_por_tipo, d.alterado_por_id, m.login AS login, d.origem, " + colunas
				+ " FROM equipe.dados_cadastrais d LEFT JOIN equipe.membro m ON d.alterado_por_tipo = 'equipe' AND m.id = d.alterado_por_id WHERE d.cliente_id = ? ORDER BY d.versao DESC")
				.param(clienteId).query((rs, i) -> {
					var ficha = new LinkedHashMap<String, @Nullable String>();
					for (String campo : RegrasDosDados.CAMPOS) {
						ficha.put(campo, rs.getString(campo));
					}
					long por = rs.getLong("alterado_por_id");
					return new Versao(rs.getInt("versao"), rs.getString("criado_em"), rs.getString("alterado_por_tipo"), rs.wasNull() ? null : por,
							rs.getString("login"),
							rs.getString("origem"), ficha);
				}).list();
	}

	/** O que falta, por cliente, na versão vigente (uma leitura só, para a lista da equipe); cliente sem versão falta tudo. Camada da equipe. */
	public Map<Long, List<String>> faltandoDosClientes() {
		var colunas = String.join(", ", RegrasDosDados.CAMPOS);
		var faltando = new LinkedHashMap<Long, List<String>>();
		jdbc.sql("SELECT DISTINCT ON (cliente_id) cliente_id, " + colunas + " FROM equipe.dados_cadastrais ORDER BY cliente_id, versao DESC").query(rs -> {
			var ficha = new LinkedHashMap<String, @Nullable String>();
			for (String campo : RegrasDosDados.CAMPOS) {
				ficha.put(campo, rs.getString(campo));
			}
			faltando.put(rs.getLong("cliente_id"), RegrasDosDados.faltando(ficha));
		});
		return faltando;
	}

	/** O que a conta guarda do Asaas: o id do cliente lá (vazio se não está ligado) e se a última atualização falhou. */
	public record ContaNoAsaas(@Nullable String asaasClienteId, boolean pendente, String razaoSocial, String documento, String emailCobranca) {
	}

	public Optional<ContaNoAsaas> contaNoAsaas(long clienteId) {
		return jdbc.sql("SELECT asaas_cliente_id, dados_no_asaas_pendente, razao_social, documento, email_cobranca FROM equipe.conta WHERE cliente_id = ?")
				.param(clienteId)
				.query((rs, i) -> new ContaNoAsaas(rs.getString(1), rs.getBoolean(2), rs.getString(3), rs.getString(4), rs.getString(5))).optional();
	}

	public void marcarPendenciaNoAsaas(long clienteId, boolean pendente) {
		jdbc.sql("UPDATE equipe.conta SET dados_no_asaas_pendente = ? WHERE cliente_id = ?").params(pendente, clienteId).update();
	}

	/** O cliente existe? (a função da V11 devolve a situação). */
	public boolean existe(long clienteId) {
		return jdbc.sql("SELECT situacao_do_cliente(?)").param(clienteId).query(String.class).optional().isPresent();
	}

	/** Os campos que mudaram de uma versão para a anterior (só os nomes). */
	public static List<String> camposAlterados(Map<String, @Nullable String> depois, @Nullable Map<String, @Nullable String> antes) {
		var nomes = new ArrayList<String>();
		for (String campo : RegrasDosDados.CAMPOS) {
			String a = antes == null ? null : antes.get(campo);
			if (!java.util.Objects.equals(a, depois.get(campo))) {
				nomes.add(campo);
			}
		}
		return nomes;
	}
}
