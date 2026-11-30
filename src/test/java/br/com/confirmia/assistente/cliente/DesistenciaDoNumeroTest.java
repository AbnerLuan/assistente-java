package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CAP1.1 a CAP1.4 (spec P1), com PostgreSQL, dois clientes e a Evolution simulada no loopback: o responsável do cliente desiste de um número que nunca conectou e não tem conversa
 * ({@code DELETE /api/cliente/numeros/{id}}); o servidor recusa o principal, o que tem sinal de já ter conectado, o que tem conversa, quem não é responsável e a equipe em modo ver; o
 * número de outro cliente é 404; e cada tentativa fica na auditoria do cliente.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class DesistenciaDoNumeroTest extends BaseDoPainelDoCliente {

	private static final long RESPONSAVEL_DE_B = 290;
	private static final long COMUM_DE_B = 291;
	private static final long RESPONSAVEL_DE_C = 390;
	private static final String META = "atend-c2-meio";

	private final EvolutionFalsa evo = EvolutionFalsa.compartilhada();
	private String responsavel;
	private String comum;

	@DynamicPropertySource
	static void evolutionViva(DynamicPropertyRegistry registro) {
		registro.add("assistente.evolution-url", () -> EvolutionFalsa.compartilhada().url());
	}

	@BeforeEach
	void cenario() {
		evo.zerar();
		criarCliente(3, "Clinica Sintetica C", "ativo");
		responsavel = usuarioDoCliente(2, RESPONSAVEL_DE_B, "resp.b", todasAsFuncoes());
		comum = usuarioDoCliente(2, COMUM_DE_B, "comum.b", Map.of("numeros", "editar", "atendimento_indicadores", "ver"));
		usuarioDoCliente(3, RESPONSAVEL_DE_C, "resp.c", todasAsFuncoes());
		// o termo de risco aceito uma vez (a versão 1 vale para os números novos): o teste da vaga cria um número depois
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '1', 'x', now(), 'manual')");
	}

	@AfterEach
	void semIntrusos() {
		assertThat(evo.estranhas()).isEmpty();
		assertThat(evo.pedidos()).noneMatch(p -> p.caminho().startsWith("/message/") || p.caminho().startsWith("/chat/"));
	}

	/** Um número do cliente sem telefone (o que ficou pela metade); {@code principal} marca o principal do cliente. */
	private static void numero(long cliente, long id, String instancia, String status, boolean principal) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO numero (id, instancia, apelido, status, principal, criado_em) VALUES (" + id + ", '"
						+ instancia + "', 'Recepcao " + id + "', '" + status + "', " + principal + ", now())");
	}

	private String linha(long id) {
		return comoSuperusuario("SELECT status || '|' || principal || '|' || coalesce(telefone, '-') FROM numero WHERE id = " + id);
	}

	private int existe(long id) {
		return Integer.parseInt(comoSuperusuario("SELECT count(*) FROM numero WHERE id = " + id));
	}

	private org.springframework.test.web.servlet.MvcResult desistir(String token, long id) {
		return pedirFora("DELETE", "/api/cliente/numeros/" + id, token, null);
	}

	private String auditoria(int status) {
		return comoSuperusuario(
				"SELECT count(*) FROM painel_auditoria WHERE tenant_id = 2 AND metodo = 'DELETE' AND rota = '/api/cliente/numeros/{id}' AND status = "
						+ status);
	}

	@Test
	void cap1_1_o_responsavel_apaga_o_numero_que_nunca_conectou_e_a_vaga_do_limite_volta() {
		numero(2, 201, META, "conectando", false);
		evo.instancia(META, "connecting", null);
		var r = desistir(responsavel, 201);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"ok\":true}");
		assertThat(existe(201)).isZero();
		assertThat(evo.instancias()).doesNotContainKey(META);
		// a vaga voltou: com o limite padrão de 1, criar outro número agora passa
		var novo = pedirFora("POST", "/api/numeros/conectar-novo", responsavel, "{\"instancia\":\"atend-c2-novo\",\"apelido\":\"Recepção\"}");
		assertThat(status(novo)).as(texto(novo)).isEqualTo(201);
	}

	@Test
	void cap1_2_recusa_o_principal_e_o_que_ja_mostra_sinal_de_ter_conectado_sem_mudar_nada() {
		numero(2, 210, "atend-c2-principal", "desconhecido", true);
		numero(2, 211, "atend-c2-ativo", "conectado", false);
		numero(2, 212, "atend-c2-fone", "desconectado", false);
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE numero SET telefone = '5500000000212' WHERE id = 212");
		numero(2, 213, "atend-c2-lid", "desconectado", false);
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE numero SET bot_lid = '123@lid' WHERE id = 213");
		numero(2, 214, "atend-c2-evo-aberta", "conectando", false);
		evo.instancia("atend-c2-evo-aberta", "open", null);
		numero(2, 215, "atend-c2-evo-dono", "desconectado", false);
		evo.instancia("atend-c2-evo-dono", "close", "5500000000215@s.whatsapp.net");
		for (long id : new long[]{210, 211, 212, 213, 214, 215}) {
			String antes = linha(id);
			var r = desistir(responsavel, id);
			assertThat(status(r)).as(id + " " + texto(r)).isEqualTo(409);
			assertThat(texto(r)).as(String.valueOf(id)).isEqualTo(id == 210 ? "{\"detail\":\"numero_principal\"}" : "{\"detail\":\"numero_ja_conectou\"}");
			assertThat(existe(id)).isEqualTo(1);
			assertThat(linha(id)).isEqualTo(antes);
		}
		assertThat(evo.instancias()).containsKeys("atend-c2-evo-aberta", "atend-c2-evo-dono");
		assertThat(evo.chamadas("delete")).isEmpty();
	}

	@Test
	void cap1_2_recusa_o_numero_com_conversa() {
		numero(2, 220, "atend-c2-conversa", "desconectado", false);
		conversaComResposta(2, 2200, 220, "5500000000220@s.whatsapp.net", "2026-10-15T10:00:00", 1);
		evo.instancia("atend-c2-conversa", "close", null);
		var r = desistir(responsavel, 220);
		assertThat(status(r)).as(texto(r)).isEqualTo(409);
		assertThat(texto(r)).isEqualTo("{\"detail\":\"numero_com_conversas\"}");
		assertThat(existe(220)).isEqualTo(1);
		assertThat(evo.chamadas("delete")).isEmpty();
	}

	@Test
	void cap1_2_quem_nao_e_o_responsavel_recebe_403_e_o_numero_fica() {
		numero(2, 230, META, "conectando", false);
		evo.instancia(META, "connecting", null);
		var r = desistir(comum, 230);
		assertThat(status(r)).isEqualTo(403);
		assertThat(texto(r)).isEqualTo("{\"detail\":\"responsavel\"}");
		assertThat(existe(230)).isEqualTo(1);
		assertThat(evo.instancias()).containsKey(META);
	}

	@Test
	void cap1_2_a_equipe_em_acesso_de_ver_e_barrada_e_em_editar_vale_como_o_responsavel() {
		numero(2, 240, META, "conectando", false);
		evo.instancia(META, "connecting", null);
		String ver = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		var recusa = desistir(ver, 240);
		assertThat(status(recusa)).isEqualTo(403);
		assertThat(texto(recusa)).isEqualTo("{\"detail\":\"somente_leitura\"}");
		assertThat(existe(240)).isEqualTo(1);
		String editar = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "desfazer o número a pedido"));
		var ok = desistir(editar, 240);
		assertThat(status(ok)).as(texto(ok)).isEqualTo(200);
		assertThat(existe(240)).isZero();
	}

	@Test
	void cap1_3_numero_de_outro_cliente_e_404_e_nada_muda_no_dele_e_a_rota_de_excluir_da_equipe_segue_403() {
		numero(3, 301, "atend-c3-meio", "conectando", false);
		evo.instancia("atend-c3-meio", "connecting", null);
		numero(2, 250, META, "conectando", false);
		var r = desistir(responsavel, 301);
		assertThat(status(r)).isEqualTo(404);
		assertThat(existe(301)).isEqualTo(1);
		assertThat(evo.instancias()).containsKey("atend-c3-meio");
		assertThat(status(pedirFora("DELETE", "/api/numeros/250", responsavel, null))).as("excluir com histórico segue só da equipe").isEqualTo(403);
		assertThat(existe(250)).isEqualTo(1);
	}

	@Test
	void cap1_2_a_evolution_fora_do_ar_nao_apaga_nada() {
		numero(2, 260, META, "conectando", false);
		evo.instancia(META, "connecting", null);
		evo.falhar("fetch", "500");
		var r = desistir(responsavel, 260);
		assertThat(status(r)).as(texto(r)).isEqualTo(502);
		assertThat(existe(260)).isEqualTo(1);
		assertThat(evo.chamadas("delete")).isEmpty();
	}

	@Test
	void cap1_2_a_conexao_que_ganha_no_meio_nao_destroi_a_instancia() {
		numero(2, 280, META, "conectando", false);
		evo.instancia(META, "connecting", null);
		// entre a leitura do número e o DELETE (durante o fetchInstances) a conexão acontece e grava o telefone
		evo.aoReceber("fetch",
				p -> PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE numero SET status = 'conectado', telefone = '5500000000280' WHERE id = 280"));
		var r = desistir(responsavel, 280);
		assertThat(status(r)).as(texto(r)).isEqualTo(409);
		assertThat(texto(r)).isEqualTo("{\"detail\":\"numero_ja_conectou\"}");
		assertThat(existe(280)).isEqualTo(1);
		assertThat(evo.instancias()).as("a conexão não é destruída").containsKey(META);
		assertThat(evo.chamadas("delete")).isEmpty();
	}

	@Test
	void cap1_2_se_a_evolution_falha_ao_excluir_a_linha_volta() {
		numero(2, 281, META, "conectando", false);
		evo.instancia(META, "connecting", null);
		evo.falhar("delete", "500");
		var r = desistir(responsavel, 281);
		assertThat(status(r)).as(texto(r)).isEqualTo(502);
		assertThat(existe(281)).as("rollback: a linha volta").isEqualTo(1);
	}

	@Test
	void cap1_2_numero_que_ja_nao_existe_e_404_no_clique_duplo() {
		numero(2, 282, META, "conectando", false);
		evo.instancia(META, "connecting", null);
		assertThat(status(desistir(responsavel, 282))).isEqualTo(200);
		assertThat(status(desistir(responsavel, 282))).isEqualTo(404);
	}

	@Test
	void cap1_4_cada_tentativa_fica_na_auditoria_do_cliente_com_o_id_do_numero() {
		numero(2, 270, META, "conectando", false);
		numero(2, 271, "atend-c2-ativo", "conectado", false);
		evo.instancia(META, "connecting", null);
		desistir(responsavel, 271);
		desistir(responsavel, 270);
		assertThat(auditoria(409)).isEqualTo("1");
		assertThat(auditoria(200)).isEqualTo("1");
		assertThat(comoSuperusuario(
				"SELECT count(*) FROM painel_auditoria WHERE tenant_id = 2 AND rota = '/api/cliente/numeros/{id}' AND alvo::text LIKE '%270%'")).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = 3 AND rota = '/api/cliente/numeros/{id}'")).isEqualTo("0");
	}
}
