package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Portes de test_spec15_textos.py (os textos das mensagens nao citam o fornecedor, e o log cita a Evolution),
 * test_spec13_permissoes.py (o catalogo poe o /qr em editar) e test_spec08_retencao_titular.py (so a parte de /qr e
 * /reconectar), para as rotas da spec 07.
 */
@ExtendWith(OutputCaptureExtension.class)
class TextosEPortesDaConexaoTest extends BaseDeConexao {

	private static void semFornecedor(String texto) {
		assertThat(texto.toLowerCase()).doesNotContain("evolution").doesNotContain("baileys").doesNotContain("whatsapp-baileys");
	}

	// port: test_ca15_2_conectar_novo_ja_existe_fora_do_bot_409
	@Test
	void ca07_3_conectar_novo_ja_existe_fora_do_bot_409_sem_citar_o_fornecedor_e_aponta_o_outro_caminho() {
		evo.instancia("joao-vendas", "open", null);
		var r = conectarNovo("joao-vendas", "J");
		assertThat(status(r)).isEqualTo(409);
		semFornecedor(texto(r));
		assertThat(corpo(r).get("detail").asString()).contains("POST /api/numeros");
	}

	// port: test_ca15_2_conectar_novo_create_already_in_use_409
	@Test
	void ca07_3_conectar_novo_create_already_in_use_409_sem_citar_o_fornecedor() {
		evo.instancia("joao-vendas", "open", null);
		evo.fetchVazio(true);
		var r = conectarNovo("joao-vendas", "J");
		assertThat(status(r)).isEqualTo(409);
		semFornecedor(texto(r));
	}

	// port: test_ca15_2_conectar_novo_ja_no_bot_409
	@Test
	void ca07_3_conectar_novo_ja_no_bot_409_sem_citar_o_fornecedor() {
		var r = conectarNovo(principal(), "P");
		assertThat(status(r)).isEqualTo(409);
		semFornecedor(texto(r));
	}

	// port: test_ca15_2_cadastrar_durante_conectar_novo_409
	@Test
	void ca07_7_cadastrar_durante_conectar_novo_409_sem_citar_o_fornecedor() {
		estado.marcarCriando("joao-vendas");
		var r = cadastrar("joao-vendas", "X");
		assertThat(status(r)).isEqualTo(409);
		semFornecedor(texto(r));
	}

	// port: test_ca15_2_id_inexistente_404
	@ParameterizedTest
	@CsvSource({ "GET,/api/numeros/999999/qr", "POST,/api/numeros/999999/reconectar" })
	void ca07_20_id_inexistente_404_sem_citar_o_fornecedor(String metodo, String url) {
		var r = enviar(metodo, url, tokenDoDono(), null);
		espera(r, 404, "Número não encontrado");
		semFornecedor(texto(r));
		assertThat(evo.pedidos()).isEmpty();
	}

	// port: test_ca15_2_502_instancia_sumida_codigo_interno_inalterado
	@Test
	void ca07_5_instancia_sumida_da_evolution_da_502_com_o_codigo_interno_inalterado_no_qr_e_no_reconectar() {
		long id = numero("b", "close");
		evo.instancias().remove("b");
		var a = qr(id);
		assertThat(status(a)).isEqualTo(502);
		assertThat(texto(a)).isEqualTo("{\"ok\":false,\"erro\":\"instancia_inexistente_na_evolution\"}");
		var b = reconectar(id);
		assertThat(status(b)).isEqualTo(502);
		assertThat(corpo(b).get("erro").asString()).isEqualTo("instancia_inexistente_na_evolution");
	}

	// port: test_ca15_3_log_de_falha_cita_evolution
	@ParameterizedTest
	@CsvSource({ "derrubar,Evolution indisponível", "500,A Evolution respondeu 500", "nao_json,A Evolution devolveu uma resposta que não é JSON" })
	void ca07_20_o_log_da_falha_do_connect_cita_a_evolution(String modo, String trecho, CapturedOutput saida) {
		long id = numero("b", "close");
		evo.falhar("connect", modo);
		reconectar(id);
		assertThat(saida.getAll()).contains(trecho);
	}

	// port: test_ca15_3_log_de_instancia_do_outro_perfil_continua
	@Test
	void ca07_20_o_log_da_instancia_do_outro_perfil_continua(CapturedOutput saida) {
		long id = semearNumero("atend-x");
		qr(id);
		assertThat(saida.getAll()).contains("Instância atend-x é do outro perfil");
	}

	// port: test_achado_qr_exige_editar_no_catalogo
	@Test
	void ca07_22_o_catalogo_poe_qr_reconectar_e_conectar_novo_em_editar() throws Exception {
		var catalogo = JSON.readTree(Files.readString(Path.of("src/test/resources/catalogo-python.json")));
		var numeros = catalogo.get("funcoes").valueStream().filter(f -> f.get("funcao").asString().equals("numeros")).findFirst().orElseThrow();
		var editar = numeros.get("editar").toString();
		for (String rota : new String[] { "\"GET\",\"/api/numeros/{id}/qr\"", "\"POST\",\"/api/numeros/conectar-novo\"",
				"\"POST\",\"/api/numeros/{id}/reconectar\"" }) {
			assertThat(editar).contains(rota);
		}
		assertThat(numeros.get("ver").toString()).doesNotContain("/qr");
		// e o Java aplica: so ver nao gera o QR (CA07.22 em PermissoesEAuditoriaDaConexaoTest)
		long ver = criarUsuario("so-ver", Map.of("numeros", "ver"));
		long b = numero("b", "close");
		assertThat(status(enviar("GET", "/api/numeros/" + b + "/qr", tokenDoUsuario(ver), null))).isEqualTo(403);
	}

	// port: test_ca08_8_numero_inexistente_nada_na_evolution (so /qr e /reconectar)
	@Test
	void ca07_20_numero_inexistente_nada_na_evolution_no_qr_e_no_reconectar() {
		espera(qr(999999), 404, "Número não encontrado");
		espera(reconectar(999999), 404, "Número não encontrado");
		assertThat(evo.pedidos()).isEmpty();
	}
}
