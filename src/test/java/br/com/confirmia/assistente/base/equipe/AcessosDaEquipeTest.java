package br.com.confirmia.assistente.base.equipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.time.Duration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.ModoDeAcesso;
import br.com.confirmia.assistente.base.cliente.PapelDaEquipe;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * O acesso da equipe a um cliente, direto na classe (spec F4, F4b, D9 e D10, CAF4.18 a CAF4.20): a abertura grava {@code equipe.acesso} e a linha na auditoria do cliente
 * acessado (e só na dele), em qualquer situação do cliente; se a auditoria falha, o acesso fica encerrado e a falha sobe; o acesso só vale do membro, não encerrado e
 * dentro da validade (relógio fixo); encerrar grava a linha de encerramento uma vez só.
 */
class AcessosDaEquipeTest extends TesteDaEquipe {

	@Autowired
	private AcessosDaEquipe acessos;

	private final SessaoDaEquipe dono = new SessaoDaEquipe(DONO_ID, "dono", PapelDaEquipe.DONO, null, ModoDeAcesso.PROPRIO);

	@BeforeEach
	void clientes() {
		criarCliente(2, "Cliente B", "ativo");
		criarCliente(3, "Cliente C", "suspenso");
		criarCliente(4, "Cliente D", "encerrado");
	}

	private String auditoriaDe(long cliente, String coluna) {
		return comoSuperusuario("SELECT string_agg(" + coluna + "::text, '|' ORDER BY id) FROM painel_auditoria WHERE tenant_id = " + cliente);
	}

	@Test
	void abrir_grava_o_acesso_e_a_linha_na_auditoria_so_do_cliente_acessado() {
		var acesso = acessos.abrir(dono, 2, ModoDeAcesso.EDITAR, "suporte do chamado 12").orElseThrow();
		assertThat(acesso.clienteId()).isEqualTo(2);
		assertThat(acesso.modo()).isEqualTo(ModoDeAcesso.EDITAR);
		assertThat(acesso.expiraEm()).isEqualTo(acesso.abertoEm().plus(Duration.ofMinutes(60)));
		assertThat(naCamadaTexto(
				"SELECT modo || '|' || motivo || '|' || cliente_id || '|' || membro_id || '|' || (encerrado_em IS NULL) FROM equipe.acesso WHERE id = "
						+ acesso.id()))
				.isEqualTo("editar|suporte do chamado 12|2|1|true");
		assertThat(auditoriaDe(2, "login")).isEqualTo("equipe:dono");
		assertThat(auditoriaDe(2, "metodo")).isEqualTo("POST");
		assertThat(auditoriaDe(2, "rota")).isEqualTo("/api/equipe/clientes/{id}/acesso");
		assertThat(auditoriaDe(2, "alvo")).isEqualTo("{\"acesso_id\": " + acesso.id() + "}");
		assertThat(auditoriaDe(2, "status")).isEqualTo("201");
		assertThat(comoSuperusuario("SELECT usuario_id FROM painel_auditoria WHERE tenant_id = 2")).as("usuario_id nulo: o filtro Administrador a acha")
				.isNull();
		assertThat(auditoriaDe(1, "id")).as("a do cliente da instalação não recebe a linha do acesso a B").isNull();
		assertThat(auditoriaDe(3, "id")).isNull();
	}

	@Test
	void o_cliente_suspenso_e_o_encerrado_tambem_se_acessam_e_o_que_nao_existe_nao() {
		assertThat(acessos.abrir(dono, 3, ModoDeAcesso.VER, null)).isPresent();
		assertThat(acessos.abrir(dono, 4, ModoDeAcesso.VER, null)).isPresent();
		assertThat(acessos.abrir(dono, 99, ModoDeAcesso.VER, null)).isEmpty();
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.acesso")).as("o cliente que não existe não grava acesso").isEqualTo("2");
		assertThat(auditoriaDe(3, "login")).isEqualTo("equipe:dono");
		assertThat(auditoriaDe(4, "login")).isEqualTo("equipe:dono");
	}

	@Test
	void falha_na_auditoria_do_cliente_encerra_o_acesso_gravado_e_a_falha_sobe() {
		PostgresDeTeste.gatilho("falha_auditoria_acesso", "BEFORE INSERT", "painel_auditoria", null, "auditoria indisponivel");
		assertThatThrownBy(() -> acessos.abrir(dono, 2, ModoDeAcesso.VER, null)).hasMessageContaining("auditoria indisponivel");
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.acesso WHERE encerrado_em IS NOT NULL")).as("o acesso gravado ficou encerrado").isEqualTo("1");
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.acesso WHERE encerrado_em IS NULL")).isEqualTo("0");
		assertThat(auditoriaDe(2, "id")).isNull();
		assertThat(acessos.vigente(1, DONO_ID)).as("nenhum acesso vale sem a linha da abertura").isEmpty();
	}

	@Test
	void falha_na_auditoria_e_tambem_no_encerramento_sobe_a_original_com_a_segunda_suprimida() {
		PostgresDeTeste.gatilho("falha_auditoria_acesso2", "BEFORE INSERT", "painel_auditoria", null, "auditoria indisponivel");
		PostgresDeTeste.gatilho("falha_encerrar_acesso2", "BEFORE UPDATE", "equipe.acesso", null, "encerramento indisponivel");
		assertThatThrownBy(() -> acessos.abrir(dono, 2, ModoDeAcesso.VER, null)).as("sobe a falha original, não a do encerramento")
				.hasMessageContaining("auditoria indisponivel").satisfies(erro -> assertThat(erro.getSuppressed()).hasSize(1)
						.allSatisfy(suprimida -> assertThat(suprimida).hasMessageContaining("encerramento indisponivel")));
		assertThat(auditoriaDe(2, "id")).isNull();
	}

	@Test
	void o_acesso_so_vale_do_membro_nao_encerrado_e_dentro_da_validade() {
		long outro = criarMembro("bia.equipe");
		var acesso = acessos.abrir(dono, 2, ModoDeAcesso.VER, null).orElseThrow();
		assertThat(acessos.vigente(acesso.id(), DONO_ID)).isPresent();
		assertThat(acessos.vigente(acesso.id(), outro)).as("de outro membro").isEmpty();
		assertThat(acessos.vigente(acesso.id() + 1, DONO_ID)).as("id que não existe").isEmpty();
		relogio.avancar(Duration.ofMinutes(59).plusSeconds(59));
		assertThat(acessos.vigente(acesso.id(), DONO_ID)).as("um segundo antes do vencimento").isPresent();
		relogio.avancar(Duration.ofSeconds(1));
		assertThat(acessos.vigente(acesso.id(), DONO_ID)).as("no vencimento").isEmpty();
	}

	@Test
	void encerrar_grava_o_encerramento_na_auditoria_do_cliente_uma_vez_so() {
		long outro = criarMembro("bia.equipe");
		var acesso = acessos.abrir(dono, 2, ModoDeAcesso.VER, null).orElseThrow();
		var daBia = new SessaoDaEquipe(outro, "bia.equipe", PapelDaEquipe.EQUIPE, null, ModoDeAcesso.PROPRIO);
		assertThat(acessos.encerrar(daBia, acesso.id())).as("acesso de outro membro: não é dela").isFalse();
		assertThat(acessos.vigente(acesso.id(), DONO_ID)).isPresent();
		assertThat(acessos.encerrar(dono, acesso.id())).isTrue();
		assertThat(acessos.vigente(acesso.id(), DONO_ID)).isEmpty();
		assertThat(auditoriaDe(2, "metodo")).isEqualTo("POST|DELETE");
		assertThat(auditoriaDe(2, "rota")).isEqualTo("/api/equipe/clientes/{id}/acesso|/api/equipe/acessos/{id}");
		assertThat(auditoriaDe(2, "status")).isEqualTo("201|204");
		assertThat(acessos.encerrar(dono, acesso.id())).as("de novo: já encerrado, sem outra linha").isTrue();
		assertThat(auditoriaDe(2, "id").split("\\|")).hasSize(2);
		assertThat(acessos.encerrar(dono, 999)).isFalse();
	}

	@Test
	void editar_sem_motivo_e_recusado_pelo_proprio_banco() {
		assertThatThrownBy(
				() -> naCamada("INSERT INTO equipe.acesso (membro_id, cliente_id, modo, aberto_em, expira_em) VALUES (1, 2, 'editar', now(), now())"))
				.hasRootCauseInstanceOf(SQLException.class).rootCause().hasMessageContaining("acesso_editar_exige_motivo");
		assertThatThrownBy(() -> naCamada(
				"INSERT INTO equipe.acesso (membro_id, cliente_id, modo, motivo, aberto_em, expira_em) VALUES (1, 2, 'editar', 'ab', now(), now())"))
				.rootCause().hasMessageContaining("acesso_editar_exige_motivo");
	}

	@Test
	void a_lista_traz_todos_os_clientes_por_id_com_a_situacao() {
		var lista = acessos.clientes();
		assertThat(lista).extracting(AcessosDaEquipe.ClienteDaLista::id).containsExactly(1L, 2L, 3L, 4L);
		assertThat(lista).extracting(AcessosDaEquipe.ClienteDaLista::situacao).containsExactly("ativo", "ativo", "suspenso", "encerrado");
	}

	@Test
	void de_dentro_de_uma_sessao_de_acesso_a_camada_nao_abre() {
		var comAcesso = new SessaoDaEquipe(DONO_ID, "dono", PapelDaEquipe.DONO, 7L, ModoDeAcesso.EDITAR);
		assertThatThrownBy(() -> ContextoDoCliente.daEquipe(comAcesso, new br.com.confirmia.assistente.base.cliente.IdDoCliente(2),
				() -> acessos.abrir(dono, 3, ModoDeAcesso.VER, null))).isInstanceOf(IllegalStateException.class);
	}
}
