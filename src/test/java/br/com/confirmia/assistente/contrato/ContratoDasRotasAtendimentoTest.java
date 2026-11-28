package br.com.confirmia.assistente.contrato;

import org.springframework.test.context.TestPropertySource;

/** CA20.3 no perfil ATENDIMENTO, com a chave dos relatórios (spec R) ligada: com ela desligada as rotas {@code /api/cliente/relatorios} não existem. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.relatorios.ativo=true",
		"assistente.relatorios.conta-em-reais.ativo=true",
		"assistente.suporte.ativo=true"})
class ContratoDasRotasAtendimentoTest extends ContratoDasRotasBase {

	@Override
	String perfil() {
		return "atendimento";
	}
}
