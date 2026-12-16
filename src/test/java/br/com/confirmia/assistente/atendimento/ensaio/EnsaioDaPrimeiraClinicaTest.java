package br.com.confirmia.assistente.atendimento.ensaio;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * Ensaio ponta a ponta da primeira clinica (lancamento de 30/11), passos 1 a 5, com o modelo de estetica COMPLETO (os textos da Ju sao ficticios, em
 * {@code nichos-completos}) e todas as chaves ligadas so aqui. Cada teste e um passo do roteiro e monta so os passos de que precisa; o banco e esvaziado entre eles.
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.local=classpath*:nichos-completos")
@Timeout(300)
class EnsaioDaPrimeiraClinicaTest extends BaseDoEnsaio {

	/** A versão vigente de cada documento: a política de privacidade na 5 (spec LD), contrato, termos de uso e termo do teste na 4, o resto na 3. */
	private static String versaoVigente(Object documento) {
		return "privacidade".equals(documento) ? "5"
				: java.util.Set.of("termos-de-uso", "contrato-de-servico", "termo-do-teste").contains(documento) ? "4" : "3";
	}

	private static String sha256Do(String arquivo) throws Exception {
		try (var entrada = EnsaioDaPrimeiraClinicaTest.class.getResourceAsStream("/termos/" + arquivo)) {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(entrada.readAllBytes()));
		}
	}

	private static String detalhe(MvcResult r) {
		var d = corpo(r).get("detail");
		return d == null ? null : d.isString() ? d.asString() : d.toString();
	}

	@Test
	void passo1_a_equipe_cria_a_clinica_com_conta_usuario_permissoes_e_aceite_manual_dos_termos_v1() throws Exception {
		var c = passo1();
		assertThat(c.clienteId).isGreaterThan(1);
		assertThat(c.login).isEqualTo(EMAIL_DA_CLINICA);
		assertThat(escalar(c.clienteId, String.class, "SELECT situacao FROM cliente WHERE id = ?", c.clienteId)).isEqualTo("ativo");
		assertThat(linhas(c.clienteId, "SELECT funcao FROM painel_permissao WHERE usuario_id = ?", c.usuarioId)).extracting(l -> l.get("funcao"))
				.contains("numeros", "atendimento_indicadores", "atendimento_conversas");
		var aceites = linhas(c.clienteId, "SELECT documento, versao, sha256, origem, evidencia, registrado_por FROM aceite ORDER BY id");
		assertThat(aceites).hasSize(3);
		for (var a : aceites) {
			assertThat(a)
					.containsEntry("versao",
							versaoVigente(a.get("documento")))
					.containsEntry("origem", "manual")
					.containsEntry("registrado_por", 1L);
			assertThat(a.get("sha256")).isEqualTo(sha256Do(a.get("documento")
					+ (java.util.Set.of("termos-de-uso", "contrato-de-servico", "termo-do-teste").contains(a.get("documento")) ? "/4.md" : "/3.md")));
			assertThat((String) a.get("evidencia")).isNotBlank();
		}
		// a clinica nao mexeu no cliente 1
		assertThat(jdbc.sql("SELECT count(*) FROM aceite").query(Long.class).single()).isZero();
	}

	@Test
	void passo2_o_usuario_entra_troca_a_senha_e_aceita_os_termos_com_versao_e_sha256() throws Exception {
		var c = passo1();
		// com a senha temporaria, so a troca de senha abre
		var login = http("POST", "/api/auth/login", null, mapa("usuario", c.login, "senha", c.senhaTemporaria));
		assertThat(status(login)).isEqualTo(200);
		var travado = httpGet("/api/numeros", corpo(login).get("token").asString());
		assertThat(status(travado)).isEqualTo(403);
		assertThat(detalhe(travado)).isEqualTo("trocar_senha");
		passo2(c);
		var aceites = linhas(c.clienteId, "SELECT documento, versao, sha256, origem, usuario_id, ip FROM aceite WHERE origem = 'painel' ORDER BY id");
		assertThat(aceites).extracting(l -> l.get("documento")).containsExactly("termos-de-uso", "privacidade", "termo-de-risco-da-conexao");
		for (var a : aceites) {
			assertThat(a)
					.containsEntry("versao",
							versaoVigente(a.get("documento")))
					.containsEntry("usuario_id", c.usuarioId);
			assertThat(a.get("sha256")).isEqualTo(sha256Do(
					a.get("documento") + "/" + versaoVigente(a.get("documento")) + ".md"));
			assertThat((String) a.get("ip")).isNotBlank();
		}
		assertThat(json(httpGet("/api/conta/aceites", c.token))).hasSize(6);
	}

	@Test
	void passo3_sem_o_termo_de_risco_a_conexao_e_recusada_antes_da_evolution_e_com_ele_o_numero_conecta() {
		var c = passo1();
		entrar(c);
		c.instancia = "atend-c" + c.clienteId + "-1";
		var recusada = http("POST", "/api/numeros/conectar-novo", c.token, mapa("instancia", c.instancia, "apelido", "Recepcao"));
		assertThat(status(recusada)).isEqualTo(409);
		assertThat(detalhe(recusada)).isEqualTo("aceite_pendente");
		assertThat(evo.pedidos()).as("nada chegou a Evolution").isEmpty();

		var r = http("POST", "/api/conta/aceites", c.token, mapa("documentos", List.of(mapa("documento", "termo-de-risco-da-conexao", "versao", "3"))));
		assertThat(status(r)).isEqualTo(201);
		// instancia de outro cliente ou sem o prefixo: 422 sem tocar a Evolution
		var errada = http("POST", "/api/numeros/conectar-novo", c.token, mapa("instancia", "atend-c1-1", "apelido", "Roubada"));
		assertThat(status(errada)).isEqualTo(422);
		assertThat(evo.pedidos()).isEmpty();

		passo3(c);
		var numero = linhas(c.clienteId, "SELECT instancia, status, ativo FROM numero").getFirst();
		assertThat(numero).containsEntry("instancia", c.instancia);
		assertThat(numero.get("status")).isEqualTo("conectado");
		assertThat(evo.webhook(c.instancia).toString()).contains("/webhook/evolution/" + c.instancia + "/");
		assertThat(evo.instancias()).containsKey(c.instancia);
		// o segundo numero passa do teto do plano (1)
		var segundo = http("POST", "/api/numeros/conectar-novo", c.token, mapa("instancia", "atend-c" + c.clienteId + "-2", "apelido", "Outro"));
		assertThat(status(segundo)).isEqualTo(403);
		assertThat(detalhe(segundo)).isEqualTo("limite_de_numeros");
	}

	@Test
	void passo4_a_equipe_aplica_o_modelo_de_estetica_e_a_clinica_nao_alcanca_a_rota() {
		var c = passo1();
		passo2(c);
		passo3(c);
		// a clinica (usuario) nao aplica o modelo: e da equipe
		var daClinica = http("POST", "/api/atendimento/numeros/" + c.numeroId + "/modelo", c.token, mapa("nicho", "estetica"));
		assertThat(status(daClinica)).isEqualTo(403);
		passo4(c);
		var linha = linhas(c.clienteId,
				"SELECT nicho, nicho_versao, ia_instrucoes, ia_base, mensagem_transferencia, modo FROM atendimento_config WHERE numero_id = ?",
				c.numeroId).getFirst();
		assertThat(linha).containsEntry("nicho", "estetica").containsEntry("modo", "ia_primeiro");
		assertThat(numero(linha.get("nicho_versao"))).isEqualTo(1);
		assertThat((String) linha.get("ia_instrucoes")).isNotBlank().doesNotContain("[A ");
		assertThat((String) linha.get("ia_base")).isNotBlank().doesNotContain("[A ");
		assertThat((String) linha.get("mensagem_transferencia")).isNotBlank().doesNotContain("[A ");
		var retomada = linhas(c.clienteId, "SELECT ligada FROM retomada_config WHERE numero_id = ?", c.numeroId);
		assertThat(retomada).hasSize(1);
		assertThat(retomada.getFirst()).containsEntry("ligada", false);
		// o cliente 1 nao mudou
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config WHERE nicho IS NOT NULL").query(Long.class).single()).isZero();
		// auditoria no cliente da clinica, com a equipe como autora
		assertThat(escalar(c.clienteId, Long.class,
				"SELECT count(*) FROM painel_auditoria WHERE rota = '/api/atendimento/numeros/{numero_id}/modelo' AND login LIKE 'equipe:%'")).isEqualTo(1L);
	}

	@Test
	void passo5_o_paciente_escreve_pelo_webhook_a_ia_responde_pela_evolution_e_a_reentrega_nao_duplica() {
		var c = ate4();
		PonteDasFalsas.nuvemRoteiro(Nuvem.responder("Oi, Maria! Posso te ajudar com a avaliacao gratuita."));
		String id = "WAENSAIO-0001";
		pacienteDiz(c, PACIENTE_1, id, "Oi, quanto custa uma limpeza de pele?", "Maria");
		vencer();
		assertThat(rodarAgendador()).isEqualTo(1);

		assertThat(enviosDe(c.instancia, PACIENTE_1)).containsExactly("Oi, Maria! Posso te ajudar com a avaliacao gratuita.");
		assertThat(envios()).as("nada saiu por outra instancia").allMatch(e -> e.instancia().equals(c.instancia));
		long conversa = conversaDaClinica(c, PACIENTE_1);
		var papeis = linhas(c.clienteId, "SELECT papel FROM mensagem WHERE conversa_id = ? ORDER BY id", conversa).stream().map(l -> l.get("papel")).toList();
		assertThat(papeis).containsExactly("user", "assistant");
		var enviada = linhas(c.clienteId, "SELECT wa_msg_id, conversa_id FROM mensagem_enviada");
		assertThat(enviada).hasSize(1);
		assertThat(enviada.getFirst().get("wa_msg_id")).isNotNull();
		// o prompt levou as instrucoes e a base do modelo aplicado
		var pedidos = PonteDasFalsas.nuvemPedidos();
		assertThat(pedidos).hasSize(1);
		assertThat(pedidos.getFirst().texto()).contains("Qual procedimento te interessa?").contains("a partir de R$ 100");

		// a Evolution reentrega o MESMO evento (mesmo wa_msg_id): nada de mensagem, pedido nem envio a mais
		postar(c.instancia, msg(PACIENTE_1, id).texto("Oi, quanto custa uma limpeza de pele?").push("Maria"));
		assentar();
		vencer();
		assertThat(rodarAgendador()).isZero();
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM mensagem WHERE conversa_id = ? AND papel = 'user'", conversa)).isEqualTo(1L);
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM webhook_evento WHERE wa_msg_id = ?", id)).isEqualTo(1L);
		assertThat(enviosDe(c.instancia, PACIENTE_1)).hasSize(1);
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(1);
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM mensagem_enviada")).isEqualTo(1L);
		// o cliente 1 nao recebeu nada disso
		assertThat(jdbc.sql("SELECT count(*) FROM mensagem").query(Long.class).single()).isZero();
	}

	@Test
	void passo5_a_evolution_fora_do_ar_nao_duplica_o_envio_quando_volta_e_o_webhook_malformado_continua_200() {
		var c = ate4();
		evo.falhar("sendtext", "500");
		PonteDasFalsas.nuvemRoteiro(Nuvem.responder("Oi! Como posso ajudar?"));
		pacienteDiz(c, PACIENTE_1, "WAENSAIO-0500", "Oi", "Maria");
		vencer();
		rodarAgendador();
		evo.curar("sendtext");
		vencer(600);
		rodarAgendador();
		assertThat(enviosDe(c.instancia, PACIENTE_1).size()).as("no maximo uma entrega da mesma resposta").isLessThanOrEqualTo(1);
		var resposta = postarJson(c.instancia, "{\"event\":\"messages.upsert\",\"data\":");
		assertThat(status(resposta)).as("webhook autenticado nunca falha para a Evolution").isEqualTo(200);
	}

	@Test
	void passo5_webhook_com_token_errado_ou_instancia_desconhecida_e_recusado_e_nada_e_gravado() {
		var c = ate4();
		var errado = chamar(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/webhook/evolution/" + c.instancia + "/token-errado")
				.contentType("application/json").content(msg(PACIENTE_1).texto("oi").json()));
		assertThat(status(errado)).isEqualTo(401);
		var desconhecida = postarJson("atend-c999-1", msg(PACIENTE_1).texto("oi").json());
		assertThat(status(desconhecida)).isEqualTo(401);
		assertThat(escalar(c.clienteId, Long.class, "SELECT count(*) FROM mensagem")).isZero();
	}
}
