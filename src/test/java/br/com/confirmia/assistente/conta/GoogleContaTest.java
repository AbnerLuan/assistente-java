package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.teste.BaseDoGoogle;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec C, C4, D7, D16, CAC.23: o que a troca do código faz com a identidade que o Google confirmou: o {@code sub} já ligado, o e-mail de uma identidade verificada (liga, sem cliente novo),
 * o e-mail novo (409 {@code aceite_pendente}, depois o cliente {@code pendente} na fila da C3) e os casos de recusa (e-mail de conta sem prova, usuário inativo, cliente encerrado,
 * outro Google já ligado, aceites errados, limites de taxa).
 */
@ExtendWith(OutputCaptureExtension.class)
class GoogleContaTest extends BaseDoGoogle {

	@Test
	void cac23_email_novo_sem_aceites_da_409_aceite_pendente_com_os_documentos_e_nada_nasce() {
		String codigo = codigoDeTroca(entrarComGoogle("sub-nova", "nova@clinica.com.br"));
		var r = trocar(codigo);
		assertThat(status(r)).isEqualTo(409);
		assertThat(r.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		var corpo = corpo(r);
		assertThat(corpo.get("detail").asString()).isEqualTo("aceite_pendente");
		assertThat(corpo.get("documentos")).hasSize(2);
		assertThat(corpo.get("documentos").get(0).propertyNames()).containsExactly("documento", "titulo", "versao");
		assertThat(List.of(corpo.get("documentos").get(0).get("documento").asString(), corpo.get("documentos").get(1).get("documento").asString()))
				.containsExactly("termos-de-uso", "privacidade");
		assertThat(clientesPendentes()).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ativacao")).isZero();
		// o 409 não consome o código: a tela repete a troca com os aceites
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE tipo = 'google' AND cadastro_id IS NOT NULL AND usado_em IS NULL"))
				.isEqualTo(1L);
	}

	@Test
	void cac23_com_os_aceites_nasce_o_cliente_pendente_com_as_duas_identidades_e_entra_na_fila(CapturedOutput saida) {
		String codigo = codigoDeTroca(entrarComGoogle("sub-nova", "Nova@Clinica.com.br"));
		assertThat(status(trocar(codigo))).isEqualTo(409);
		var r = comAceites(codigo);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		String sessao = corpo(r).get("token").asString();

		long clienteId = escalarNaCamada(Long.class, "SELECT cliente_id FROM equipe.ativacao WHERE origem = 'autocadastro'");
		assertThat(escalarNoCliente(clienteId, String.class, "SELECT nome || '/' || situacao FROM cliente WHERE id = ?", clienteId))
				.isEqualTo("Dra. Ana Google/pendente");
		var usuario = linhasNoCliente(clienteId, "SELECT id, login, ativo, trocar_senha, senha_hash FROM painel_usuario").getFirst();
		assertThat(usuario).containsEntry("login", "nova@clinica.com.br").containsEntry("trocar_senha", false).containsEntry("ativo", true);
		assertThat(escalarNoCliente(clienteId, Long.class, "SELECT count(*) FROM painel_permissao")).isZero();
		// a senha é um hash que ninguém conhece: nenhuma das senhas de teste confere, e o hash não é o texto de nada que o fluxo viu
		assertThat(usuario.get("senha_hash").toString()).doesNotContain("sub-nova").doesNotContain(codigo);
		var login = enviar("POST", "/api/auth/login", null, json("usuario", "nova@clinica.com.br", "senha", SENHA));
		assertThat(status(login)).isEqualTo(401);
		// as duas identidades verificadas
		var identidades = linhasNoCliente(clienteId, "SELECT tipo, valor, verificado_em IS NOT NULL AS verificada FROM identidade_do_usuario ORDER BY tipo");
		assertThat(identidades).extracting(i -> i.get("tipo")).containsExactly("email", "google");
		assertThat(identidades).extracting(i -> i.get("valor")).containsExactly("nova@clinica.com.br", "sub-nova");
		assertThat(identidades).allSatisfy(i -> assertThat(i).containsEntry("verificada", true));
		// os aceites de quem aceitou, com o IP
		var aceites = linhasNoCliente(clienteId, "SELECT documento, versao, sha256, ip, origem, usuario_id FROM aceite ORDER BY documento");
		assertThat(aceites).extracting(a -> a.get("documento")).containsExactly("privacidade", "termos-de-uso");
		assertThat(aceites).allSatisfy(a -> assertThat(a).containsEntry("origem", "cadastro").containsEntry("usuario_id", usuario.get("id")));
		assertThat(aceites).allSatisfy(a -> assertThat(a.get("ip")).isNotNull());
		// a sessão é a do usuário novo, que só alcança as rotas livres (cliente pendente) e está na fila da C3
		var situacao = obter("/api/conta/situacao", sessao);
		assertThat(corpo(situacao).get("situacao").asString()).isEqualTo("pendente");
		assertThat(corpo(situacao).get("formulario").asString()).isEqualTo("nenhum");
		assertThat(status(obter("/api/numeros", sessao))).isEqualTo(403);
		assertThat(clientesPendentes()).isEqualTo(1);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ativacao WHERE cliente_id = ? AND responsavel_usuario_id = ?", clienteId,
				usuario.get("id")))
				.isEqualTo(1L);
		var fila = obter("/api/equipe/cadastros/" + clienteId, tokenDaEquipe());
		assertThat(status(fila)).as(texto(fila)).isEqualTo(200);
		assertThat(saida.getAll()).doesNotContain(codigo).doesNotContain("nova@clinica.com.br").doesNotContain("sub-nova");
		// o código foi usado: de novo é 410, e não nasce um segundo cliente
		assertThat(status(comAceites(codigo))).isEqualTo(410);
		assertThat(clientesPendentes()).isEqualTo(1);
	}

	private org.springframework.test.web.servlet.MvcResult comAceites(String codigo) {
		return trocar(codigo, aceitesDoCadastro());
	}

	@Test
	void cac23_email_de_identidade_verificada_liga_o_google_a_esse_usuario_sem_cliente_novo() {
		var conta = contaPorEmail("ana@clinica.com.br");
		assertThat(identidadesDoGoogle(conta)).isZero();
		long clientesAntes = totalDeClientes();
		String codigo = codigoDeTroca(entrarComGoogle("sub-da-ana", "Ana@Clinica.com.br"));
		var r = trocar(codigo);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(obter("/api/eu", corpo(r).get("token").asString())).get("id").asLong()).isEqualTo(conta.usuarioId());
		assertThat(totalDeClientes()).isEqualTo(clientesAntes);
		assertThat(escalarNoCliente(conta.clienteId(), String.class, "SELECT valor FROM identidade_do_usuario WHERE tipo = 'google'")).isEqualTo("sub-da-ana");
		assertThat(escalarNoCliente(conta.clienteId(), Long.class,
				"SELECT count(*) FROM identidade_do_usuario WHERE tipo = 'google' AND verificado_em IS NOT NULL")).isEqualTo(1L);
		// da próxima vez entra pelo sub, mesmo com outro e-mail no Google
		var seguinte = trocar(codigoDeTroca(entrarComGoogle("sub-da-ana", "outro@exemplo.com.br")));
		assertThat(status(seguinte)).isEqualTo(200);
		assertThat(corpo(obter("/api/eu", corpo(seguinte).get("token").asString())).get("id").asLong()).isEqualTo(conta.usuarioId());
		assertThat(identidadesDoGoogle(conta)).isEqualTo(1L);
		// o pedido de aceites de um usuário que já existe não vale nada: a troca com aceites não cria cliente
		var comAceites = trocar(codigoDeTroca(entrarComGoogle("sub-da-ana", "ana@clinica.com.br")), aceitesDoCadastro());
		assertThat(status(comAceites)).isEqualTo(200);
		assertThat(totalDeClientes()).isEqualTo(clientesAntes);
	}

	@Test
	void um_email_que_e_so_login_de_um_usuario_sem_identidade_verificada_nunca_e_ligado() {
		var criado = criarCliente("Clínica Antiga", "antiga@clinica.com.br");
		long clientesAntes = totalDeClientes();
		var r = trocar(codigoDeTroca(entrarComGoogle("sub-da-antiga", "antiga@clinica.com.br")), aceitesDoCadastro());
		assertThat(status(r)).isEqualTo(409);
		assertThat(detalhe(r)).isEqualTo("conta_existente");
		assertThat(escalarNoCliente(criado.clienteId(), Long.class, "SELECT count(*) FROM identidade_do_usuario")).isZero();
		assertThat(totalDeClientes()).isEqualTo(clientesAntes);
		// o mesmo vale para o login de um membro da equipe
		var membro = trocar(codigoDeTroca(entrarComGoogle("sub-do-dono", "dono")), aceitesDoCadastro());
		assertThat(status(membro)).isIn(409, 422);
		assertThat(clientesPendentes()).isZero();
	}

	@Test
	void usuario_inativo_ou_cliente_encerrado_nao_entra_nem_ganha_identidade() {
		var inativo = contaPorEmail("ana@clinica.com.br");
		PostgresDeTeste.compartilhado().semearComoDono(inativo.clienteId(), "UPDATE painel_usuario SET ativo = false WHERE id = " + inativo.usuarioId());
		var r = trocar(codigoDeTroca(entrarComGoogle("sub-da-ana", "ana@clinica.com.br")));
		assertThat(status(r)).isEqualTo(401);
		assertThat(identidadesDoGoogle(inativo)).isZero();

		var encerrada = contaPorEmail("bia@clinica.com.br");
		PostgresDeTeste.compartilhado().semearComoDono(encerrada.clienteId(), "UPDATE cliente SET situacao = 'encerrado' WHERE id = " + encerrada.clienteId());
		var e = trocar(codigoDeTroca(entrarComGoogle("sub-da-bia", "bia@clinica.com.br")));
		assertThat(status(e)).isEqualTo(401);
		assertThat(identidadesDoGoogle(encerrada)).isZero();
		// já ligado, o cliente encerrado também não entra
		ligarGoogle(encerrada, "sub-da-bia");
		assertThat(status(trocar(codigoDeTroca(entrarComGoogle("sub-da-bia", "bia@clinica.com.br"))))).isEqualTo(401);
	}

	@Test
	void usuario_que_ja_tem_outro_google_ou_sub_de_outra_conta_nao_e_religado() {
		var ana = contaPorEmail("ana@clinica.com.br");
		ligarGoogle(ana, "sub-antigo-da-ana");
		// outro Google (outro sub) com o mesmo e-mail verificado: não vira segunda identidade
		var r = trocar(codigoDeTroca(entrarComGoogle("sub-de-outra-pessoa", "ana@clinica.com.br")));
		assertThat(status(r)).isEqualTo(409);
		assertThat(detalhe(r)).isEqualTo("google_ja_ligado");
		assertThat(identidadesDoGoogle(ana)).isEqualTo(1L);
		assertThat(escalarNoCliente(ana.clienteId(), String.class, "SELECT valor FROM identidade_do_usuario WHERE tipo = 'google'"))
				.isEqualTo("sub-antigo-da-ana");
		// o sub de uma conta nunca abre a sessão de outra pelo e-mail: o sub manda
		var bia = contaPorEmail("bia@clinica.com.br");
		var pelaBia = trocar(codigoDeTroca(entrarComGoogle("sub-antigo-da-ana", "bia@clinica.com.br")));
		assertThat(status(pelaBia)).isEqualTo(200);
		assertThat(corpo(obter("/api/eu", corpo(pelaBia).get("token").asString())).get("id").asLong()).isEqualTo(ana.usuarioId()).isNotEqualTo(bia.usuarioId());
	}

	@Test
	void aceites_errados_da_422_sem_consumir_o_codigo_e_email_que_nao_serve_de_login_da_422() {
		String codigo = codigoDeTroca(entrarComGoogle("sub-nova", "nova@clinica.com.br"));
		for (List<java.util.Map<String, String>> ruim : List.of(
				List.of(java.util.Map.of("documento", "termos-de-uso", "versao", "1")),
				List.of(java.util.Map.of("documento", "termos-de-uso", "versao", "9"), java.util.Map.of("documento", "privacidade", "versao", "1")),
				List.of(java.util.Map.of("documento", "termos-de-uso", "versao", "1"), java.util.Map.of("documento", "termos-de-uso", "versao", "1"),
						java.util.Map.of("documento", "privacidade", "versao", "1")))) {
			assertThat(status(trocar(codigo, ruim))).isEqualTo(422);
		}
		assertThat(clientesPendentes()).isZero();
		// o código segue valendo
		assertThat(status(trocar(codigo, aceitesDoCadastro()))).isEqualTo(200);
		// e-mail com + não serve de login
		var comMais = trocar(codigoDeTroca(entrarComGoogle("sub-mais", "ana+teste@clinica.com.br")), aceitesDoCadastro());
		assertThat(status(comMais)).isEqualTo(422);
		assertThat(clientesPendentes()).isEqualTo(1);
	}

	@Test
	void duas_trocas_ao_mesmo_tempo_com_o_mesmo_codigo_criam_um_cliente_so() throws Exception {
		String codigo = codigoDeTroca(entrarComGoogle("sub-nova", "nova@clinica.com.br"));
		var inicio = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(4)) {
			var futuros = new ArrayList<Future<Integer>>();
			for (int i = 0; i < 4; i++) {
				futuros.add(pool.submit(() -> {
					inicio.await();
					return status(trocar(codigo, aceitesDoCadastro()));
				}));
			}
			inicio.countDown();
			var statuses = new ArrayList<Integer>();
			for (var f : futuros) {
				statuses.add(f.get());
			}
			assertThat(statuses).containsOnlyOnce(200).filteredOn(s -> s != 200).containsOnly(410);
		}
		assertThat(clientesPendentes()).isEqualTo(1);
	}

	@Test
	void o_limite_de_cadastros_por_dia_vale_para_o_cliente_novo_do_google_e_o_de_ip_antes_do_scrypt() {
		String codigo = codigoDeTroca(entrarComGoogle("sub-nova", "nova@clinica.com.br"));
		naCamada(
				j -> j.sql("INSERT INTO equipe.tentativa (tipo, chave, criado_em) SELECT 'cadastro_dia', 'total', now() FROM generate_series(1, 30)").update());
		var r = trocar(codigo, aceitesDoCadastro());
		assertThat(status(r)).isEqualTo(503);
		assertThat(detalhe(r)).isEqualTo("cadastro_indisponivel");
		assertThat(clientesPendentes()).isZero();
		// o código não foi gasto: assim que a cota volta, vale
		naCamada(j -> j.sql("DELETE FROM equipe.tentativa").update());
		assertThat(status(trocar(codigo, aceitesDoCadastro()))).isEqualTo(200);
	}

	@Test
	void o_limite_de_10_trocas_por_ip_por_minuto_da_429_com_retry_after() {
		for (int i = 0; i < 10; i++) {
			assertThat(status(trocarDeIp("A".repeat(43), "198.51.100.50"))).isEqualTo(410);
		}
		var estourou = trocarDeIp("A".repeat(43), "198.51.100.50");
		assertThat(status(estourou)).isEqualTo(429);
		assertThat(estourou.getResponse().getHeader("Retry-After")).isNotBlank();
		assertThat(status(trocarDeIp("A".repeat(43), "198.51.100.51"))).isEqualTo(410);
		// o limite vem antes de qualquer outra coisa, inclusive do código bom
		var conta = contaPorEmail("ana@clinica.com.br");
		ligarGoogle(conta, "sub-da-ana");
		String codigo = codigoDeTroca(entrarComGoogle("sub-da-ana", "ana@clinica.com.br"));
		assertThat(status(trocarDeIp(codigo, "198.51.100.50"))).isEqualTo(429);
		assertThat(status(trocar(codigo))).isEqualTo(200);
	}

	@Test
	void o_corpo_da_troca_e_validado_como_o_resto_da_api() {
		assertThat(status(enviar("POST", "/api/conta/google/trocar", null, "{}"))).isEqualTo(422);
		assertThat(status(enviar("POST", "/api/conta/google/trocar", null, json("codigo", "x", "extra", 1)))).isEqualTo(422);
		assertThat(status(enviar("POST", "/api/conta/google/trocar", null, json("codigo", "x", "aceites", "texto")))).isEqualTo(422);
		assertThat(status(enviar("POST", "/api/conta/google/trocar", null, "[1]"))).isEqualTo(422);
	}
}
