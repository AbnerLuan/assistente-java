package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.empresa.DadosDaEmpresa;
import br.com.confirmia.assistente.base.seguranca.TokensDoWebhook;
import br.com.confirmia.assistente.base.teste.BaseDoCadastro;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec C, C2, D15, CAC.11: o cliente {@code pendente} entra no painel (login e sessão valem) e só alcança as rotas livres, mesmo com permissão gravada à força; o webhook da
 * instância dele responde {@code 200 {"ok": true}} sem gravar nada; as tarefas de fundo não o percorrem.
 */
class ClientePendenteTest extends BaseDoCadastro {

	@Autowired
	private TokensDoWebhook webhook;
	@Autowired
	private PercursoDosClientes percurso;

	private long clienteId;
	private long usuarioId;
	private String sessao;

	@BeforeEach
	void cadastrarEVerificar() {
		cadastrar("ana@clinica.com.br");
		var r = verificar(carteiro.tokenDoUltimo());
		sessao = corpo(r).get("token").asString();
		clienteId = escalarNaCamada(Long.class, "SELECT cliente_id FROM equipe.ativacao WHERE origem = 'autocadastro'");
		usuarioId = escalarNoCliente(clienteId, Long.class, "SELECT id FROM painel_usuario");
	}

	@Test
	void cac11_o_login_funciona_e_a_situacao_diz_pendente() {
		var login = enviar("POST", "/api/auth/login", null, json("usuario", "ana@clinica.com.br", "senha", SENHA));
		assertThat(status(login)).as(texto(login)).isEqualTo(200);
		String token = corpo(login).get("token").asString();
		var situacao = obter("/api/conta/situacao", token);
		assertThat(status(situacao)).isEqualTo(200);
		assertThat(corpo(situacao).propertyNames()).containsExactly("situacao", "formulario", "aceites_pendentes", "suporte");
		// CAU4.2: o e-mail do suporte vem sempre; sem SUPORTE_WHATSAPP configurado o WhatsApp é nulo
		assertThat(corpo(situacao).get("suporte").get("email").asString()).isEqualTo(DadosDaEmpresa.PADRAO.email());
		assertThat(corpo(situacao).get("suporte").get("whatsapp").isNull()).isTrue();
		assertThat(corpo(situacao).get("situacao").asString()).isEqualTo("pendente");
		assertThat(corpo(situacao).get("formulario").asString()).isEqualTo("nenhum");
		assertThat(corpo(situacao).get("aceites_pendentes")).isEmpty();
		assertThat(status(obter("/api/eu", token))).isEqualTo(200);
		assertThat(status(obter("/api/conta/aceites", token))).isEqualTo(200);
	}

	@Test
	void cac11_toda_rota_fora_das_livres_da_403_mesmo_com_permissao_gravada_a_forca() {
		PostgresDeTeste.compartilhado().semearComoDono(clienteId,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + usuarioId + ", 'numeros', 'editar')",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + usuarioId + ", 'atendimento_conversas', 'editar')");
		for (String rota : new String[]{"/api/numeros", "/api/atendimento/aguardando", "/api/atendimento/indicadores"}) {
			var r = obter(rota, sessao);
			assertThat(status(r)).as(rota).isEqualTo(403);
			assertThat(detalhe(r)).as(rota).isEqualTo("cliente_pendente");
		}
		var conectar = enviar("POST", "/api/numeros/conectar-novo", sessao, json("instancia", "atend-c" + clienteId + "-1"));
		assertThat(status(conectar)).isEqualTo(403);
		assertThat(detalhe(conectar)).isEqualTo("cliente_pendente");
	}

	@Test
	void cac11_o_webhook_da_instancia_dele_da_200_sem_gravar_nada() {
		String instancia = "atend-c" + clienteId + "-1";
		PostgresDeTeste.compartilhado().semearComoDono(clienteId,
				"INSERT INTO numero (instancia, apelido, principal, ativo, status, criado_em) VALUES ('" + instancia
						+ "', 'N', false, true, 'desconhecido', now())");
		var corpo = "{\"event\":\"messages.upsert\",\"instance\":\"" + instancia
				+ "\",\"data\":{\"key\":{\"remoteJid\":\"5511999990000@s.whatsapp.net\",\"fromMe\":false,"
				+ "\"id\":\"WAID-PENDENTE\"},\"pushName\":\"Fulano\",\"message\":{\"conversation\":\"oi\"},\"messageType\":\"conversation\"}}";
		var pedido = MockMvcRequestBuilders.post("/webhook/evolution/" + instancia + "/" + webhook.token(instancia)).contentType("application/json")
				.content(corpo.getBytes(StandardCharsets.UTF_8));
		var r = ForaDoContexto.chamar(() -> chamar(pedido));
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"ok\":true}");
		assertThat(escalarNoCliente(clienteId, Long.class, "SELECT count(*) FROM mensagem")).isZero();
		assertThat(escalarNoCliente(clienteId, Long.class, "SELECT count(*) FROM webhook_evento")).isZero();
		assertThat(escalarNoCliente(clienteId, Long.class, "SELECT count(*) FROM atendimento_conversa")).isZero();
	}

	@Test
	void cac11_nenhuma_tarefa_de_fundo_percorre_o_cliente_pendente() {
		var ativos = new ArrayList<Long>();
		ForaDoContexto.chamar(() -> percurso.paraCada(Alcance.ATIVOS, "teste", c -> ativos.add(c.valor())));
		assertThat(ativos).containsExactly(1L).doesNotContain(clienteId);
		// o expurgo percorre todos (o prazo de guarda vale para qualquer cliente): o pendente aparece no percurso TODOS
		var todos = new ArrayList<Long>();
		ForaDoContexto.chamar(() -> percurso.paraCada(Alcance.TODOS, "teste", c -> todos.add(c.valor())));
		assertThat(todos).contains(1L, clienteId);
	}

	@Test
	void cac11_o_cliente_vira_ativo_e_as_rotas_com_permissao_passam_a_valer() {
		PostgresDeTeste.compartilhado().semearComoDono(clienteId,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + usuarioId + ", 'numeros', 'ver')");
		assertThat(status(obter("/api/numeros", sessao))).isEqualTo(403);
		org.springframework.jdbc.core.simple.JdbcClient.create(PostgresDeTeste.compartilhado().comoSuperusuario())
				.sql("UPDATE public.cliente SET situacao = 'ativo' WHERE id = ?").param(clienteId).update();
		assertThat(status(obter("/api/numeros", sessao))).isEqualTo(200);
	}
}
