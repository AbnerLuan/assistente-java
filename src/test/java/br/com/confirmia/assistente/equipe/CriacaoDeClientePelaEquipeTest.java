package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.teste.BaseDaConta;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec C, C1, D12 e D13, CAC.1, CAC.2 e CAC.3: a equipe cria um cliente e o primeiro usuário dele. O cliente nasce ativo, com as permissões da D13, a senha temporária
 * aparece só na resposta (nunca em log, auditoria ou banco em claro), o login com ela obriga a troca; e-mail já usado dá 409 sem criar nada; falha no meio não deixa
 * cliente ativo sem usuário; só o membro da equipe chama.
 */
@ExtendWith(OutputCaptureExtension.class)
class CriacaoDeClientePelaEquipeTest extends BaseDaConta {

	/** A D13 (com o nível que o catálogo permite: {@code atendimento_fila} só tem {@code ver}). */
	// A D13 da conta revista pela spec P: D5 (sai a sombra e a configuração técnica, entra cliente_config, P2) e D16 (entra cliente_equipe, P4)
	private static final Map<String, String> GRADE_DA_D13 = comAgenda(
			Map.of("numeros", "editar", "atendimento_indicadores", "ver", "atendimento_conversas", "editar",
					"atendimento_envio", "editar", "atendimento_fila", "ver", "cliente_config", "editar", "atendimento_bloqueios",
					"editar", "atendimento_exclusao", "editar", "cliente_relatorio", "editar", "cliente_equipe", "editar"));

	/** A AG3 (DAG3.1) acrescenta a função agenda ao padrão do responsável. */
	private static Map<String, String> comAgenda(Map<String, String> grade) {
		var todas = new java.util.HashMap<>(grade);
		todas.put("agenda", "editar");
		return Map.copyOf(todas);
	}

	@Test
	void cac1_cria_cliente_ativo_conta_usuario_e_as_permissoes_da_d13(CapturedOutput saida) {
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Clínica Teste", "estetica", "Dra. Ana", "Ana.Clinica@Exemplo.com.br "));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(r.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		var corpo = corpo(r);
		assertThat(corpo.propertyNames()).containsExactly("cliente_id", "usuario_id", "login", "senha_temporaria");
		long clienteId = corpo.get("cliente_id").asLong();
		long usuarioId = corpo.get("usuario_id").asLong();
		String senha = corpo.get("senha_temporaria").asString();
		assertThat(corpo.get("login").asString()).isEqualTo("ana.clinica@exemplo.com.br");
		assertThat(senha).hasSize(16).matches("[A-Za-z0-9_-]{16}").isNotEqualTo(senha.toLowerCase());

		// o cliente, a conta (equipe.ativacao) e o primeiro usuário
		assertThat(escalarNoCliente(clienteId, String.class, "SELECT nome || '/' || situacao FROM cliente WHERE id = ?", clienteId))
				.isEqualTo("Clínica Teste/ativo");
		var ativacao = linhasNaCamada("SELECT responsavel_usuario_id, nicho, origem, criado_por, aprovado_por, aprovado_em IS NOT NULL AS aprovado "
				+ "FROM equipe.ativacao WHERE cliente_id = ?", clienteId).getFirst();
		assertThat(ativacao).containsEntry("responsavel_usuario_id", usuarioId).containsEntry("nicho", "estetica").containsEntry("origem", "equipe")
				.containsEntry("criado_por", 1L).containsEntry("aprovado_por", 1L).containsEntry("aprovado", true);
		var usuario = linhasNoCliente(clienteId, "SELECT login, nome, ativo, trocar_senha, senha_hash, tenant_id FROM painel_usuario WHERE id = ?", usuarioId)
				.getFirst();
		assertThat(usuario).containsEntry("login", "ana.clinica@exemplo.com.br").containsEntry("nome", "Dra. Ana").containsEntry("ativo", true)
				.containsEntry("trocar_senha", true).containsEntry("tenant_id", clienteId);
		// só o hash vai para o banco
		assertThat((String) usuario.get("senha_hash")).startsWith("scrypt$").doesNotContain(senha);
		// exatamente as permissões da D13
		var grade = new LinkedHashMap<String, String>();
		linhasNoCliente(clienteId, "SELECT funcao, nivel FROM painel_permissao WHERE usuario_id = ?", usuarioId)
				.forEach(l -> grade.put((String) l.get("funcao"), (String) l.get("nivel")));
		assertThat(grade).isEqualTo(GRADE_DA_D13);
		// nenhuma das funções de fora
		assertThat(grade).doesNotContainKeys("conversas", "atendimento_envio_massa", "atendimento_integracao", "atendimento_assistente", "logs");

		// a senha não está em log, na auditoria (do cliente novo e da instalação) nem em coluna nenhuma do banco
		assertThat(saida.getAll()).doesNotContain(senha);
		assertThat(escalarNoCliente(clienteId, Long.class, "SELECT count(*) FROM painel_auditoria WHERE alvo::text LIKE ? OR login LIKE ?", "%" + senha + "%",
				"%" + senha + "%")).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria WHERE alvo::text LIKE ? OR login LIKE ? OR rota LIKE ?")
				.params("%" + senha + "%", "%" + senha + "%", "%" + senha + "%").query(Long.class).single()).isZero();
		// a auditoria do cliente novo diz quem criou, sem a senha nem o e-mail
		var auditoria = linhasNoCliente(clienteId, "SELECT login, metodo, rota, alvo::text AS alvo, status FROM painel_auditoria");
		assertThat(auditoria).hasSize(1);
		assertThat(auditoria.get(0)).containsEntry("login", "equipe:dono").containsEntry("metodo", "POST").containsEntry("rota", "/api/equipe/clientes")
				.containsEntry("status", 201L);
		assertThat((String) auditoria.get(0).get("alvo")).contains("\"cliente_id\": " + clienteId).doesNotContain("exemplo");
	}

	@Test
	void cac1_o_login_com_a_senha_temporaria_obriga_a_troca() {
		var criado = criarCliente("Clínica B", "b@exemplo.com.br");
		var login = enviar("POST", "/api/auth/login", null, json("usuario", criado.login(), "senha", criado.senha()));
		assertThat(status(login)).as(texto(login)).isEqualTo(200);
		String token = corpo(login).get("token").asString();
		assertThat(status(obter("/api/eu", token))).isEqualTo(200);
		assertThat(corpo(obter("/api/eu", token)).get("trocar_senha").asBoolean()).isTrue();
		var numeros = obter("/api/numeros", token);
		assertThat(status(numeros)).isEqualTo(403);
		assertThat(detalhe(numeros)).isEqualTo("trocar_senha");
	}

	@Test
	void cac1_o_cliente_novo_nao_ve_nada_do_cliente_da_instalacao_e_o_inverso() {
		jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('da-instalacao', 'p', 'm', now(), now())").update();
		var criado = criarCliente("Clínica C", "c@exemplo.com.br");
		liberarDaTrocaDeSenha(criado);
		assertThat(escalarNoCliente(criado.clienteId(), Long.class, "SELECT count(*) FROM agente")).isZero();
		// o usuário novo lê os números do cliente dele (nenhum) e não os da instalação
		jdbc.sql("INSERT INTO numero (instancia, apelido, criado_em) VALUES ('atend-teste', 'Da instalação', now())").update();
		var r = obter("/api/numeros", tokenDoUsuarioNoCliente(criado.usuarioId()));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r)).isEmpty();
	}

	@Test
	void cac2_email_ja_usado_em_outro_cliente_ou_na_equipe_da_409_e_nada_e_criado() {
		long clientesAntes = totalDeClientes();
		var primeiro = criarCliente("Clínica D", "d@exemplo.com.br");
		assertThat(totalDeClientes()).isEqualTo(clientesAntes + 1);
		// mesmo e-mail (inclusive em outra caixa e com espaços): 409
		for (String email : List.of("d@exemplo.com.br", "D@Exemplo.com.br", " d@exemplo.com.br ")) {
			var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Outra", "estetica", "Outro", email));
			assertThat(status(r)).as(email).isEqualTo(409);
			assertThat(detalhe(r)).isEqualTo("Já existe um usuário com esse login");
		}
		// login de usuário da instalação (cliente 1)
		jdbc.sql("INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em) VALUES ('ana@da-instalacao.com', 'Ana', 'x', now(), now())")
				.update();
		assertThat(status(enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Outra", "estetica", "Ana", "ana@da-instalacao.com"))))
				.isEqualTo(409);
		// login de membro da equipe
		naCamada(j -> j.sql("INSERT INTO equipe.membro (login, nome, senha_hash, papel, trocar_senha, criado_em, atualizado_em) "
				+ "VALUES ('bia@equipe.com', 'Bia', 'x', 'equipe', false, now(), now())").update());
		assertThat(status(enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Outra", "estetica", "Bia", "bia@equipe.com"))))
				.isEqualTo(409);
		// nada foi criado nos 409 (nem cliente, nem conta)
		assertThat(totalDeClientes()).isEqualTo(clientesAntes + 1);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ativacao")).isEqualTo(1L);
		assertThat(primeiro.clienteId()).isGreaterThan(1);
	}

	@Test
	void cac2_falha_no_meio_nao_deixa_cliente_ativo_sem_usuario() {
		PostgresDeTeste.gatilho("falha_usuario_c1", "BEFORE INSERT", "painel_usuario", "NEW.login = 'falha@exemplo.com.br'",
				"falha de teste no INSERT do usuário");
		// a exceção não tratada vira 500 no contêiner; o MockMvc a devolve ao teste
		assertThatThrownBy(
				() -> enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Clínica que falha", "estetica", "X", "falha@exemplo.com.br")))
				.hasMessageContaining("falha de teste no INSERT do usuário");
		// a criação é atômica (CAC.2): a falha desfaz tudo, nem cliente encerrado sobra
		var clientes = PostgresDeTeste.compartilhado().comoSuperusuario();
		try (var c = clientes.getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT situacao FROM cliente WHERE nome = 'Clínica que falha'")) {
			assertThat(rs.next()).isFalse();
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ativacao")).isZero();
		// nenhum cliente pendente ou ativo (fora o 1) sem usuário
		assertThat(totalDeClientesAtivosOuPendentesSemUsuario()).isZero();
		PostgresDeTeste.removerGatilho("falha_usuario_c1");
		// e a mesma criação, agora sem a falha, funciona
		assertThat(
				status(enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Clínica que falha", "estetica", "X", "falha@exemplo.com.br"))))
				.isEqualTo(201);
	}

	@Test
	void cac3_usuario_do_painel_recebe_403_master_nas_duas_rotas() {
		long id = criarUsuario("ana.painel", Map.of("numeros", "editar"));
		for (String[] rota : new String[][]{{"/api/equipe/clientes", corpoDoCliente("X", "estetica", "Y", "y@exemplo.com.br")},
				{"/api/equipe/clientes/1/aceites", json("documento", "termos-de-uso", "versao", "2", "evidencia", "x")}}) {
			var r = enviar("POST", rota[0], tokenDoUsuarioNoCliente(id), rota[1]);
			assertThat(status(r)).as(rota[0]).isEqualTo(403);
			assertThat(detalhe(r)).isEqualTo("master");
		}
		assertThat(status(enviar("POST", "/api/equipe/clientes", null, corpoDoCliente("X", "estetica", "Y", "y@exemplo.com.br")))).isEqualTo(401);
		assertThat(totalDeClientes()).isEqualTo(1L);
	}

	@Test
	void corpo_invalido_da_422_e_nada_e_criado() {
		long antes = totalDeClientes();
		var casos = List.of(
				"{}",
				"[]",
				"\"texto\"",
				json("nome", "", "nicho", "estetica", "responsavel", Map.of("nome", "Y", "email", "y@exemplo.com.br")),
				json("nome", "x".repeat(121), "nicho", "estetica", "responsavel", Map.of("nome", "Y", "email", "y@exemplo.com.br")),
				json("nome", "X", "nicho", "odonto", "responsavel", Map.of("nome", "Y", "email", "y@exemplo.com.br")),
				json("nome", "X", "nicho", "estetica"),
				json("nome", "X", "nicho", "estetica", "responsavel", "texto"),
				json("nome", "X", "nicho", "estetica", "responsavel", Map.of("nome", "Y")),
				json("nome", "X", "nicho", "estetica", "responsavel", Map.of("nome", "Y", "email", "y+1@exemplo.com.br")),
				json("nome", "X", "nicho", "estetica", "responsavel", Map.of("nome", "Y", "email", "joão@exemplo.com.br")),
				json("nome", "X", "nicho", "estetica", "responsavel", Map.of("nome", "Y", "email", "a".repeat(52) + "@exemplo.com")),
				json("nome", "X", "nicho", "estetica", "responsavel", Map.of("nome", "Y", "email", "sem-arroba")),
				json("nome", "X", "nicho", "estetica", "responsavel", Map.of("nome", "Y", "email", "y@exemplo.com.br", "extra", 1)),
				json("nome", "X", "nicho", "estetica", "responsavel", Map.of("nome", "Y", "email", "y@exemplo.com.br"), "plano", "x"),
				json("nome", 5, "nicho", "estetica", "responsavel", Map.of("nome", "Y", "email", "y@exemplo.com.br")));
		for (String corpo : casos) {
			var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpo);
			assertThat(status(r)).as(corpo).isEqualTo(422);
		}
		assertThat(status(enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), "{nao é json"))).isEqualTo(422);
		assertThat(totalDeClientes()).isEqualTo(antes);
	}

	@Test
	void o_corpo_da_422_nao_devolve_o_email_enviado() {
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("X", "estetica", "Y", "segredo+invalido@exemplo.com.br"));
		assertThat(status(r)).isEqualTo(422);
		assertThat(texto(r)).doesNotContain("segredo");
	}

	private long totalDeClientes() {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM cliente")) {
			rs.next();
			return rs.getLong(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private long totalDeClientesAtivosOuPendentesSemUsuario() {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM cliente c WHERE c.id <> 1 AND c.situacao IN ('ativo', 'pendente') "
						+ "AND NOT EXISTS (SELECT 1 FROM painel_usuario u WHERE u.tenant_id = c.id)")) {
			rs.next();
			return rs.getLong(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
