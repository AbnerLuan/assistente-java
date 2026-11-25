package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;

/**
 * CA14.20 (spec 14, D11), perfil ATENDIMENTO: percorre o catalogo, como test_ca13_2/3/4/6 do Python (painel/test_spec13_permissoes.py)
 * e test_ver_em_atendimento_config_tentando_o_put_direto / test_ca25_1_* (test_qa_spec25_envio.py). Toda rota do recorte com e sem
 * cada nivel; 401 sem token, ruim, alg=none e expirado; 403 {"detail": funcao}; trocar_senha; sem efeito quando negado.
 */
class PermissoesDoPainelDoAtendimentoTest extends BaseDoPainelDoAtendimento {

	static final String AUSENTE = "Token ausente: faça login em /api/auth/login";
	static final String INVALIDO = "Token inválido ou expirado";

	/** metodo, rota-modelo (como no catalogo, sem o prefixo /api/atendimento... com ele), funcao, nivel exigido, status de sucesso. */
	record R(String metodo, String modelo, String funcao, String nivel, int sucesso) {

		@Override
		public String toString() {
			return metodo + " " + modelo;
		}
	}

	static final List<R> ROTAS = List.of(
			new R("GET", "/conversas", "atendimento_conversas", "ver", 200),
			new R("GET", "/conversas/{c}", "atendimento_conversas", "ver", 200),
			new R("GET", "/conversas/{c}/mensagens", "atendimento_conversas", "ver", 200),
			new R("GET", "/conversas/{c}/mensagens/{m}/imagem", "atendimento_conversas", "ver", 200),
			new R("POST", "/conversas/{c}/estado", "atendimento_conversas", "editar", 200),
			new R("POST", "/conversas/{c}/mensagens", "atendimento_envio", "editar", 201),
			new R("GET", "/numeros/{n}/config", "atendimento_config", "ver", 200),
			new R("PUT", "/numeros/{n}/config", "atendimento_config", "editar", 200),
			new R("GET", "/comandos", "atendimento_config", "ver", 200),
			new R("GET", "/modos", "atendimento_config", "ver", 200),
			new R("GET", "/numeros/resumo", "atendimento_config", "ver", 200),
			new R("GET", "/numeros/{n}/custos", "atendimento_config", "ver", 200),
			new R("GET", "/numeros/{n}/grupos", "atendimento_config", "ver", 200),
			new R("GET", "/aguardando", "atendimento_fila", "ver", 200),
			new R("GET", "/numeros/{n}/bloqueios", "atendimento_bloqueios", "ver", 200),
			new R("POST", "/numeros/{n}/bloqueios", "atendimento_bloqueios", "editar", 201),
			new R("DELETE", "/numeros/{n}/bloqueios/{j}", "atendimento_bloqueios", "editar", 200),
			new R("DELETE", "/contatos/{n}/{j}", "atendimento_exclusao", "editar", 200));

	static Stream<Arguments> rotas() {
		return ROTAS.stream().map(Arguments::of);
	}

	static Stream<Arguments> rotasDeEdicao() {
		return ROTAS.stream().filter(r -> r.nivel().equals("editar")).map(Arguments::of);
	}

	static Stream<Arguments> rotasDeLeitura() {
		return ROTAS.stream().filter(r -> r.nivel().equals("ver")).map(Arguments::of);
	}

	long conv;
	long msgImagem;
	int sequencia;

	@BeforeEach
	void semear() {
		conv = conversaDoAtendimento(numA, CLI, "ia", "Ana");
		msgImagem = mensagem(conv, "user", "[imagem] foto", "2026-10-12T09:00:00", "WA-IMG");
		evo.midia(JPEG);
		evo.corpoDosGrupos("[]");
		sequencia = 0;
	}

	private Resp chamar(R r, String token) {
		String url = r.modelo().replace("{c}", "" + conv).replace("{m}", "" + msgImagem).replace("{n}", "" + numA)
				.replace("{j}", CLI_TEL);
		if (r.metodo().equals("DELETE") && r.modelo().contains("bloqueios")) {
			jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, NULL, '2026-10-01T00:00:00') ON CONFLICT DO NOTHING")
					.params(numA, CLI).update();
		}
		String corpo = switch (r.metodo() + " " + r.modelo()) {
			case "POST /conversas/{c}/estado" -> "{\"estado\":\"humano\"}";
			case "POST /conversas/{c}/mensagens" -> "{\"chave\":\"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaa" + "%04d".formatted(++sequencia) + "\",\"texto\":\"oi\"}";
			case "PUT /numeros/{n}/config" -> "{}";
			case "POST /numeros/{n}/bloqueios" -> "{\"jid\":\"5542999990009\"}";
			default -> null;
		};
		return http(r.metodo(), API + url, token, corpo);
	}

	private static String tokenAlgNone() {
		var b64 = Base64.getUrlEncoder().withoutPadding();
		return b64.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8)) + "."
				+ b64.encodeToString("{\"sub\":\"admin\"}".getBytes(StandardCharsets.UTF_8)) + ".";
	}

	@Test
	void ca14_20_o_catalogo_tem_cada_rota_do_recorte_na_funcao_e_nivel_certos() {
		for (R r : ROTAS) {
			String[] exigencia = CatalogoDePermissoes.exigencia(r.metodo(), "/api/atendimento" + r.modelo()
					.replace("{c}", "{conversa_id}").replace("{m}", "{mensagem_id}").replace("{n}", "{numero_id}").replace("{j}", "{jid}"));
			assertThat(exigencia).as(r.toString()).isNotNull();
			assertThat(exigencia[0]).as(r.toString()).isEqualTo(r.funcao());
			assertThat(exigencia[1]).as(r.toString()).isEqualTo(r.nivel());
		}
		assertThat(CatalogoDePermissoes.FUNCOES.get("atendimento_envio").niveis()).as("ver nao existe na grade").containsExactly("editar");
		assertThat(CatalogoDePermissoes.FUNCOES.get("atendimento_exclusao").niveis()).containsExactly("editar");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca14_20_o_dono_alcanca_toda_rota_do_recorte(R r) {
		assertThat(chamar(r, tokenDoDono).status()).isEqualTo(r.sucesso());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca14_20_sem_token_401_ausente_sem_efeito(R r) {
		var antes = tabela("conversa");
		var resp = chamar(r, null);
		assertThat(resp.status()).isEqualTo(401);
		assertThat(resp.detail()).isEqualTo(AUSENTE);
		assertThat(envios()).isEmpty();
		assertThat(tabela("conversa")).isEqualTo(antes);
		assertThat(auditoriaDoAtendimento()).isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca14_20_token_ruim_alg_none_ou_expirado_401_invalido(R r) {
		String expirado = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofSeconds(-10))), SEGREDO);
		String outroSegredo = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofHours(1))),
				"outro-segredo-qualquer-com-mais-de-32-bytes");
		for (String token : new String[]{"lixo", "a.b.c", tokenAlgNone(), expirado, outroSegredo}) {
			var resp = chamar(r, token);
			assertThat(resp.status()).as(token).isEqualTo(401);
			assertThat(resp.detail()).isEqualTo(INVALIDO);
		}
		assertThat(envios()).isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca14_20_usuario_sem_a_funcao_403_com_o_nome_da_funcao_e_sem_efeito(R r) {
		long outraFuncao = criarUsuario("sem-" + Math.abs(r.hashCode()), Map.of("logs", "editar"));
		var antes = tabela("conversa");
		var resp = chamar(r, tokenDoUsuario(outraFuncao));
		assertThat(resp.status()).isEqualTo(403);
		assertThat(resp.detail()).isEqualTo(r.funcao());
		assertThat(envios()).isEmpty();
		assertThat(tabela("conversa")).isEqualTo(antes);
		// a rota DELETE de bloqueio semeia o bloqueio antes de chamar (ver chamar): ele fica, e nenhum outro nasce
		assertThat(contar("bloqueio_contato", "")).isEqualTo(r.metodo().equals("DELETE") && r.modelo().contains("bloqueios") ? 1 : 0);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasDeEdicao")
	void ca14_20_com_ver_na_funcao_a_escrita_da_403_e_com_editar_passa(R r) {
		if (r.funcao().equals("atendimento_envio") || r.funcao().equals("atendimento_exclusao")) {
			// nao ha nivel ver na grade destas funcoes: a linha gravada como "ver" nao vale (o Python grava e recusa)
			long u = criarUsuario("ver-" + r.funcao(), Map.of(r.funcao(), "ver"));
			assertThat(chamar(r, tokenDoUsuario(u)).status()).isEqualTo(403);
		}
		else {
			long u = criarUsuario("ver-" + r.funcao(), Map.of(r.funcao(), "ver"));
			var resp = chamar(r, tokenDoUsuario(u));
			assertThat(resp.status()).isEqualTo(403);
			assertThat(resp.detail()).isEqualTo(r.funcao());
		}
		long e = criarUsuario("editar-" + r.funcao(), Map.of(r.funcao(), "editar"));
		assertThat(chamar(r, tokenDoUsuario(e)).status()).isEqualTo(r.sucesso());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasDeLeitura")
	void ca14_20_com_ver_a_leitura_passa_inclusive_a_imagem(R r) {
		long u = criarUsuario("leitor-" + r.funcao(), Map.of(r.funcao(), "ver"));
		assertThat(chamar(r, tokenDoUsuario(u)).status()).isEqualTo(r.sucesso());
	}

	@Test
	void ca14_20_com_ver_em_conversas_a_imagem_abre_e_o_estado_da_403() {
		long u = criarUsuario("conv-ver", Map.of("atendimento_conversas", "ver"));
		String t = tokenDoUsuario(u);
		assertThat(http("GET", API + "/conversas/" + conv + "/mensagens/" + msgImagem + "/imagem", t, (String) null).status()).isEqualTo(200);
		var r = http("POST", API + "/conversas/" + conv + "/estado", t, "{\"estado\":\"humano\"}");
		assertThat(r.status()).isEqualTo(403);
		assertThat(r.detail()).isEqualTo("atendimento_conversas");
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
	}

	@Test
	void ca14_20_com_ver_em_config_o_put_direto_da_403_atendimento_config() {
		// port: test_ver_em_atendimento_config_tentando_o_put_direto
		long u = criarUsuario("cfg-ver", Map.of("atendimento_config", "ver"));
		var antes = tabela("atendimento_config");
		var r = http("PUT", API + "/numeros/" + numA + "/config", tokenDoUsuario(u), "{\"agrupamento_s\":99}");
		assertThat(r.status()).isEqualTo(403);
		assertThat(r.detail()).isEqualTo("atendimento_config");
		assertThat(tabela("atendimento_config")).isEqualTo(antes);
	}

	@Test
	void ca14_20_quem_so_tem_indicadores_nao_alcanca_modos() {
		long u = criarUsuario("ind", Map.of("atendimento_indicadores", "ver"));
		var r = http("GET", API + "/modos", tokenDoUsuario(u), (String) null);
		assertThat(r.status()).isEqualTo(403);
		assertThat(r.detail()).isEqualTo("atendimento_config");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca14_20_usuario_com_trocar_senha_recebe_403_trocar_senha_em_toda_rota(R r) {
		long u = criarUsuario("troca-" + Math.abs(r.hashCode()), Map.of(r.funcao(), "editar"), 1, 1, 1);
		var resp = chamar(r, tokenDoUsuario(u));
		assertThat(resp.status()).isEqualTo(403);
		assertThat(resp.detail()).isEqualTo("trocar_senha");
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca14_20_usuario_desativado_ou_de_versao_velha_401() {
		long u = criarUsuario("velho", Map.of("atendimento_fila", "ver"), 5, 1, 0);
		assertThat(http("GET", API + "/aguardando", tokenDoUsuario(u, 1), (String) null).status()).isEqualTo(401);
		long d = criarUsuario("inativo", Map.of("atendimento_fila", "ver"), 1, 0, 0);
		assertThat(http("GET", API + "/aguardando", tokenDoUsuario(d), (String) null).status()).isEqualTo(401);
	}
}
