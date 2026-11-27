package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.atendimento.LeituraDoResumo;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.limites.ConsumoDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * A fotografia dos clientes (spec Suporte, S1; CAS.2, CAS.3 e CAS.7): A (2 números, um desconectado há 40 min, 3 mensagens, US$ 17 de limite 20) e B (nada), uma volta com o
 * relógio fixo, chamada direto numa thread sem cliente como o laço de produção.
 */
@ExtendWith(OutputCaptureExtension.class)
class FotografiaDosClientesTest extends BaseDoSuporte {

	private static final String TRES_RECEBIDA = "2026-10-15T13:50:00";

	@Autowired
	private FotografiaDosClientes fotografia;
	@MockitoSpyBean
	private LeituraDoResumo leitura;
	@Autowired
	private ConsumoDoCliente consumo;

	@BeforeEach
	void semearAeB() {
		numero(A, 11, "conectado", "2026-10-15T14:00:00");
		numero(A, 12, "desconectado", "2026-10-15T13:50:00");
		conversaComMensagens(A, 21, 11, "5500000000011@s.whatsapp.net", "2026-10-15T13:00:00", "2026-10-15T13:30:00", TRES_RECEBIDA);
		limiteDeCusto(A, "20");
		custoDeIa(A, "17", "2026-10-03T10:00:00");
		// o pedido de A que falhou nas últimas 24 h, e outro (sem erro) que não conta
		semear(A,
				"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, erro) VALUES ('p-erro', 21, 'real', '2026-10-15T08:00:00', '2026-10-15T08:00:05', 'timeout')",
				"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em) VALUES ('p-bom', 21, 'real', '2026-10-15T09:00:00', '2026-10-15T09:00:05')");
	}

	private FotografiaDosClientes.Volta voltar() {
		return ForaDoContexto.chamar(fotografia::voltar);
	}

	@Test
	void cas2_uma_linha_por_cliente_com_os_numeros_de_a_e_os_zeros_e_nulos_de_b() {
		var volta = voltar();
		assertThat(volta.fotografados()).isEqualTo(2);
		assertThat(volta.falhas()).isZero();
		assertThat(resumo(A, "numeros_total")).isEqualTo("2");
		assertThat(resumo(A, "numeros_conectados")).isEqualTo("1");
		assertThat(resumo(A, "numero_pior_status")).isEqualTo("desconectado");
		assertThat(resumo(A, "to_char(numero_pior_status_em, 'YYYY-MM-DD\"T\"HH24:MI:SS')")).isEqualTo("2026-10-15T13:50:00");
		assertThat(resumo(A, "to_char(ultima_recebida_em, 'YYYY-MM-DD\"T\"HH24:MI:SS')")).isEqualTo(TRES_RECEBIDA);
		assertThat(resumo(A, "custo_ia_mes_usd::numeric(12,2)")).isEqualTo("17.00");
		assertThat(resumo(A, "limite_custo_ia_usd::numeric(12,2)")).isEqualTo("20.00");
		assertThat(resumo(A, "custo_ia_percentual")).isEqualTo("85");
		assertThat(resumo(A, "falhas_24h")).isEqualTo("1");
		assertThat(resumo(A, "situacao")).isEqualTo("ativo");
		assertThat(resumo(A, "assinatura")).isEqualTo("sem_assinatura");
		assertThat(resumo(A, "erro_em")).isNull();
		assertThat(resumo(B, "numeros_total")).isEqualTo("0");
		assertThat(resumo(B, "numeros_conectados")).isEqualTo("0");
		assertThat(resumo(B, "numero_pior_status")).isNull();
		assertThat(resumo(B, "ultima_recebida_em")).isNull();
		assertThat(resumo(B, "falhas_24h")).isEqualTo("0");
		assertThat(resumo(B, "esperando_agora")).isEqualTo("0");
		assertThat(resumo(B, "custo_ia_mes_usd::numeric(12,2)")).isEqualTo("0.00");
		assertThat(resumo(B, "limite_custo_ia_usd::numeric(12,2)")).as("sem linha de limite, vale o padrão da configuração").isEqualTo("20.00");
		assertThat(resumo(B, "custo_ia_percentual")).isEqualTo("0");
	}

	@Test
	void cas2_sem_limite_de_custo_nao_ha_percentual() {
		semear(A, "UPDATE limite_do_cliente SET custo_ia_mes_usd = NULL WHERE tenant_id = 1");
		voltar();
		assertThat(resumo(A, "limite_custo_ia_usd")).isNull();
		assertThat(resumo(A, "custo_ia_percentual")).isNull();
		assertThat(resumo(A, "custo_ia_mes_usd::numeric(12,2)")).isEqualTo("17.00");
	}

	@Test
	void cas2_o_custo_e_as_falhas_batem_com_o_consumo_e_com_os_indicadores_do_mesmo_periodo() {
		voltar();
		// o consumo de A pelo código que já existe e as falhas pela rota de indicadores de A (um usuário de A, dia de hoje)
		String token = tokenDoUsuarioDeA();
		var indicadores = corpo(obterFora("/api/atendimento/indicadores?desde=2026-10-15&ate=2026-10-15", token));
		assertThat(resumo(A, "falhas_24h")).isEqualTo(indicadores.get("saude").get("falhas").get("total").asString());
		var custo = new AtomicReference<BigDecimal>();
		ForaDoContexto.executar(() -> ContextoDoCliente.executar(new IdDoCliente(A), () -> custo.set(consumo.custoDoMes())));
		assertThat(new BigDecimal(resumo(A, "custo_ia_mes_usd"))).isEqualByComparingTo(custo.get());
		assertThat(resumo(A, "custo_ia_percentual"))
				.isEqualTo(String.valueOf(custo.get().multiply(BigDecimal.valueOf(100)).divide(new BigDecimal("20"), 0, RoundingMode.FLOOR)));
	}

	@Test
	void cas2_uma_segunda_volta_atualiza_a_mesma_linha_sem_duplicar() {
		voltar();
		semear(A,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, status_em, criado_em) VALUES (13, 'inst-13', 'Terceiro', '5500000000013', 'conectado', now(), now())");
		voltar();
		assertThat(naCamadaTexto("SELECT count(*) FROM equipe.resumo_do_cliente")).isEqualTo("2");
		assertThat(resumo(A, "numeros_total")).isEqualTo("3");
	}

	@Test
	void cas3_a_falha_de_a_nao_impede_b_e_a_fica_com_o_resumo_anterior_e_erro_em(CapturedOutput saida) {
		voltar();
		semear(A, "UPDATE numero SET status = 'conectado' WHERE id = 12");
		relogio.avancar(java.time.Duration.ofMinutes(5));
		semear(B,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, status_em, criado_em) VALUES (31, 'inst-31', 'Recepcao B', '5500000000031', 'conectado', now(), now())");
		Mockito.doAnswer(chamada -> {
			if (ContextoDoCliente.exigir().valor() == A) {
				throw new IllegalStateException("falha forçada no cliente A com SENTINELA-DA-MENSAGEM");
			}
			return chamada.callRealMethod();
		}).when(leitura).medir();
		var volta = voltar();
		assertThat(volta.fotografados()).isEqualTo(1);
		assertThat(volta.falhas()).isEqualTo(1);
		assertThat(resumo(B, "numeros_total")).as("B foi atualizado").isEqualTo("1");
		assertThat(resumo(A, "numeros_conectados")).as("A fica com o resumo anterior").isEqualTo("1");
		assertThat(resumo(A, "numero_pior_status")).isEqualTo("desconectado");
		assertThat(resumo(A, "erro_em")).as("e o erro marcado").isNotNull();
		assertThat(saida.getAll()).contains("Tarefa fotografia dos clientes: falha no cliente 1").doesNotContain("SENTINELA-DA-MENSAGEM")
				.doesNotContain("falha forçada");
		Mockito.reset(leitura);
		voltar();
		assertThat(resumo(A, "numeros_conectados")).as("sem a falha, A volta a ser fotografado").isEqualTo("2");
		assertThat(resumo(A, "erro_em")).isNull();
	}

	@Test
	void cas3_a_falha_na_primeira_fotografia_cria_a_linha_so_com_o_erro() {
		Mockito.doAnswer(chamada -> {
			if (ContextoDoCliente.exigir().valor() == A) {
				throw new IllegalStateException("falha forçada");
			}
			return chamada.callRealMethod();
		}).when(leitura).medir();
		voltar();
		assertThat(resumo(A, "erro_em")).isNotNull();
		assertThat(resumo(A, "numeros_total")).isNull();
		assertThat(resumo(B, "numeros_total")).isEqualTo("0");
		var itens = corpo(obterFora(LISTA, tokenDoDonoDaEquipe()));
		var a = itens.get(0).get("id").asLong() == A ? itens.get(0) : itens.get(1);
		assertThat(a.get("erro_em").isNull()).isFalse();
		assertThat(a.get("atualizado_ha_s").isNull()).as("nunca calculou: sem \"atualizado há\"").isTrue();
		assertThat(a.get("calculado_em").isNull()).isTrue();
		assertThat(a.get("atencao")).extracting(n -> n.asString()).contains("fotografia_falhou");
	}

	// --- CAS.7: o dia do teste ---

	@Test
	void cas7_o_dia_do_teste_conta_os_dias_corridos_desde_o_inicio_no_fuso_da_instalacao() {
		relogio.definir(java.time.LocalDateTime.of(2026, 12, 2, 10, 0, 0));
		assertThat(DiaDoTeste.de("2026-11-29", relogio)).isEqualTo(3);
		assertThat(DiaDoTeste.de("2026-12-02", relogio)).as("o dia do início é o 0").isZero();
		assertThat(DiaDoTeste.de("2026-12-03", relogio)).as("início no futuro: sem dia").isNull();
		assertThat(DiaDoTeste.de(null, relogio)).isNull();
	}

	@Test
	void cas7_o_inicio_vem_da_assinatura_em_teste_ou_da_aprovacao_e_sem_nenhum_dos_dois_e_nulo() {
		naCamada("INSERT INTO equipe.plano (id, codigo, nome, preco_mensal_centavos) VALUES (1, 'basico', 'Basico', 100)",
				"INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, teste_ate, criado_em, atualizado_em) VALUES (" + A
						+ ", 1, 'mensal', 'teste', '2026-12-13', '2026-11-29T09:00:00', now())");
		naCamada(
				"INSERT INTO equipe.membro (id, login, nome, senha_hash, papel, trocar_senha, criado_em, atualizado_em) VALUES (9, 'quem.aprova', 'Quem', 'x', 'equipe', false, now(), now())",
				"INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em, aprovado_em, aprovado_por) VALUES (" + B
						+ ", 1, 'estetica', 'equipe', now(), '2026-11-27T10:00:00', 9)");
		voltar();
		assertThat(resumo(A, "inicio_do_teste::text")).isEqualTo("2026-11-29");
		assertThat(resumo(A, "assinatura")).isEqualTo("teste");
		assertThat(resumo(B, "inicio_do_teste::text")).as("sem assinatura, a aprovação").isEqualTo("2026-11-27");
		naCamada("UPDATE equipe.assinatura SET estado = 'ativa' WHERE cliente_id = " + A, "DELETE FROM equipe.ativacao WHERE cliente_id = " + B);
		voltar();
		assertThat(resumo(A, "inicio_do_teste::text")).as("fora do teste o dia segue contando desde o início").isEqualTo("2026-11-29");
		assertThat(resumo(A, "assinatura")).isEqualTo("ativa");
		assertThat(resumo(B, "inicio_do_teste")).as("sem assinatura e sem aprovação, nulo").isNull();
	}

	@Test
	void cas7_sem_assinatura_e_sem_aprovacao_a_lista_nao_tem_dia_do_teste() {
		voltar();
		var itens = corpo(obterFora(LISTA, tokenDoDonoDaEquipe()));
		for (var item : itens) {
			assertThat(item.get("dia_do_teste").isNull()).isTrue();
		}
	}
}
