# FI-1: testes alterados e a regra que os justifica

Lista para o PR da spec `fi1-validacao-e-erros.md`. Regras: 1 coerção frouxa sai; 2 o 422 sem `type`/`input`/`ctx`/`url`; 3 loc do
JSON malformado só `["body"]`; 4 token e permissão antes do corpo; 5 passe sem o jiter; 6 405 sem `Content-Length` explícito.
Teste de comportamento (status, `loc`, `msg` de campo faltando e de limite) não mudou. Para os testes que dizem "qual foi o erro",
o `type` virou a categoria deduzida da `msg` (`base/teste/CategoriaDoErro422`, nova): a asserção continua conferindo o mesmo erro.

## Regra 1 (coerção frouxa): 10 testes e 2 goldens
- `agentes/AgentesCrudTest.ca05_5_ativo_aceita_texto_e_numero_como_o_pydantic_em_modo_lax` virou `..._ativo_so_aceita_true_ou_false_do_json`.
- `agentes/AgentesCrudTest.ca05_5_campos_faltando_ou_nulos_ou_de_tipo_errado_dao_o_422_do_pydantic`: `"talvez"` e `7` em `ativo` dão `Input should be a valid boolean`.
- `conversas/CadastroDeConversaTest.ca06_3_booleanos_lax_do_pydantic_nos_campos_do_corpo` virou `..._booleanos_do_corpo_so_aceitam_true_e_false`.
- `conversas/CadastroDeConversaTest.ca06_4_tipos_errados_dos_campos_dao_o_type_do_pydantic`: bool com texto/número e `destino_id` `"x"`/`1.5` dão a msg de tipo.
- `conversas/EdicaoDeConversaTest.ca06_5_booleano_com_texto_estranho_da_bool_parsing_e_lax_aceita_yes_e_1` virou `..._booleano_so_aceita_true_e_false_do_json`.
- `conversas/ApagarEDestinoDeConversaTest.ca06_7_id_do_destino_aceita_texto_numerico_lax_e_recusa_float_com_fracao` virou `..._id_do_destino_so_aceita_inteiro_do_json`.
- `numeros/DestinoDoNumeroPessoalTest.ca02_6_destino_com_id_como_texto_numerico_e_aceito_como_o_pydantic_lax` virou `..._da_422_e_com_inteiro_e_aceito`.
- `numeros/ValidacaoDeNumerosTest.ca02_4_ativo_aceita_as_formas_do_pydantic_lax_true_false_yes_no_on_off_1_0` virou `..._ativo_so_aceita_true_e_false_do_json`.
- `numeros/ValidacaoDeNumerosTest.ca02_4_patch_invalido_da_422_no_formato_do_pydantic_e_nao_muda_nada`: casos "ativo sim" e "ativo 2" (msg de tipo).
- `servicos/ServicosCrudTest.ca05_9_campos_faltando_ou_de_tipo_errado_dao_o_422_do_pydantic`: `ativo` `"talvez"`.
- Golden: `put-api-conversas-id--422.json` nos dois perfis (msg do bool).
- Fica como era: o texto da URL (caminho e consulta) segue convertido (`?autorizada=yes`, `?so_saude=1`, `auto=1` do painel de Logs), porque
  é sempre texto; só o JSON do corpo ficou estrito.

## Regra 2 (422 sem `type`): 16 testes, 4 ajudantes e 48 goldens
- Ajudantes: `painel/BaseDePainel` (`erros`, `Erro`), `numeros/BaseDeNumeros.espera422Pydantic`, `atendimento/envios/BaseDoEnvioEmMassa.tipos422`,
  `atendimento/painel/BaseDoPainelDoAtendimento.tipos422`: o item só tem `loc` e `msg`; a categoria sai da `msg`.
- `atendimento/assistente/CorpoDoPerguntarTest.ruim` (chaves `loc`, `msg`), `atendimento/envios/FormatoCruTest.ca16_22_422_do_pydantic_so_com_loc_msg_e_type_sem_input`,
  `atendimento/painel/FormatoCruEHerdadosTest.ca14_23_422_nunca_ecoa_o_input`, `conversas/HerdadosDeConversasTest.ca06_18_campo_invalido_da_o_422_do_pydantic_so_com_loc_msg_type`
  e `painel/HerdadosDoPainelTest` (mesmas chaves), `numeros/ValidacaoDeNumerosTest.ca02_4_o_item_do_422_nao_traz_input_ctx_nem_url_so_loc_msg_type`.
- `numeros/ValidacaoDeNumerosTest.ca02_4_dois_campos_invalidos_dao_dois_erros_na_ordem_dos_campos`, `numeros/conexao/ContratoDaConexaoBase` (padrão da instância),
  `sessao/UsuariosCrudTest.ca04_9_campos_internos_nao_entram_pelo_cadastro_nem_pela_edicao` e `ca04_9_faltando_campos_obrigatorios_ou_corpo_nao_objeto_da_422`: leem a `msg`, não o `type`.
- `atendimento/indicadores/ContratoDosIndicadoresTest.ca15_22_status_do_contrato_sao_200_e_422_...` e `PeriodoEValidacaoTest.ca15_1_422_do_pydantic_para_41_caracteres_em_desde_e_em_ate`: sem `type`.
- `numeros/ContratoDeNumerosBase.ca02_16_as_respostas_do_contrato_...` (nos dois perfis): o item não tem `type` e o schema do contrato também não.
- `base/erro/PydanticRealEstritoTest`: saem as asserções de `tipo()` e o teste `d6_a_entrada_do_erro_e_o_valor_enviado` (o `input` não existe mais).
- `sessao/PasseServidorRealTest` (3 testes de corpo grande): não procuram mais `"too_long"` no corpo.
- Goldens: 48 de 422 só perdem o `type` de cada item.

## Regra 3 (loc do JSON malformado): 8 testes (com parâmetros, 20 casos)
- `admins/AdminsTest.ca06_15_corpo_invalido_da_422_do_pydantic`, `conversas/HerdadosDeConversasTest.ca06_18_json_invalido_da_422_json_invalid_com_a_posicao` (7 rotas),
  `painel/HerdadosDoPainelTest` (mesmo teste, 5 rotas), `conversas/EdicaoDeConversaTest` (json inválido), `numeros/CorpoAntesDoTokenTest` (ajudante `jsonInvalido` e
  `ca02_17_teto_corpo_exatamente_no_teto...`: procura `JSON decode error`), `numeros/ValidacaoDeNumerosTest.ca02_4_corpo_que_nao_e_json_da_422_json_invalid_com_a_posicao_do_python_e_nao_grava`
  (5 corpos, sem a posição; virou `..._com_loc_so_body_...`), `sessao/UsuariosCrudTest`: `loc` `["body"]` em vez de `["body", <pos>]`.

## Regra 4 (token e permissão antes do corpo): 17 testes (com parâmetros, 34 casos)
- `conversas/HerdadosDeConversasTest` (7 rotas) e `painel/HerdadosDoPainelTest` (5 rotas): `..._json_invalido_sem_token_ou_com_token_ruim_da_401_antes_do_corpo...`,
  `..._json_invalido_com_usuario_so_ver_da_403_antes_do_corpo_e_audita_403` e `..._utf8_invalido_da_400_so_com_token_valido_e_401_sem_ele`.
- `numeros/CorpoAntesDoTokenTest`: `ca02_17_json_invalido_sem_token_da_401...`, `..._com_token_ruim_da_401...`, `..._com_usuario_so_ver_da_403...`.
- `numeros/conexao/PermissoesEAuditoriaDaConexaoTest`: `ca07_22_so_ver_com_corpo_json_invalido...da_403...` e `ca07_23_json_invalido_sem_token...da_401...`.
- `sessao/CorpoJsonUtf8InvalidoTest`: `ca04_13_so_com_token_valido_em_toda_rota_com_corpo_json_e_401_sem_ele` e `ca04_13_usuario_sem_permissao_recebe_o_403_e_nao_o_400`.
- `sessao/AuditoriaDasEscritasNovasTest.ca04_14_corpo_json_invalido_com_token_valido_vira_linha_422_e_com_token_ruim_da_401_sem_linha`,
  `sessao/UsuariosCrudTest.ca04_9_para_o_nao_dono_o_403_vem_antes_da_validacao_do_modelo_e_do_json_invalido`.
- `atendimento/envios/PermissoesELeituraTest.ca16_21_413_acima_de_1_mib_e_400_para_utf8_invalido_so_com_token_valido_nas_5_rotas_post`,
  `atendimento/painel/AuditoriaDoPainelDoAtendimentoTest.ca14_21_o_403_vem_antes_do_corpo_malformado_e_ganha_linha_pelo_token`,
  `atendimento/painel/FormatoCruEHerdadosTest.ca14_23_utf8_invalido_da_400_so_com_token_valido_e_401_sem_ele` (4 rotas).
- Não mudaram: os testes do teto de 1 MiB (413). Decisão: o 413 só limita o que se lê e continua antes do token; o que passa para depois é a
  decodificação (400 de UTF-8 inválido) e o JSON (422), como diz a auditoria `nucleo #5` ("422/400 antes do 401/403").

## Regra 5 (passe sem o jiter)
- `sessao/JsonDoJiterTest` (11 métodos, a tabela de 137 casos) e `src/test/resources/passe/jiter-casos.json` saem.
- `sessao/PasseCorpoTest`: saem `ca09_8_cada_linha_do_jiter_casos_da_o_status_e_o_corpo_do_python` (137 casos) e `ca09_8_a_tabela_tem_os_casos_da_d8_e_os_20_do_python`;
  entram `ca09_8_json_malformado_da_422_com_loc_body_e_nunca_grava` (7 corpos), `ca09_8_bytes_que_nao_sao_utf8_dao_422_json_decode_error` e
  `ca09_8_json_que_nao_e_objeto_ou_sem_passe_ou_com_passe_de_outro_tipo_dao_422`. Os demais (limite de bytes, Content-Length, passe forjado) não mudaram.

## Regra 6 (405)
- `atendimento/CallbackHttpRealTest.ca13_19_get_no_callback_da_405_method_not_allowed`: o corpo pode chegar em pedaços (sem `Content-Length`); o teste procura o JSON dentro dele.
- Novo `base/erro/MetodoNaoPermitidoTest` (2 testes, CAFI1.6).
