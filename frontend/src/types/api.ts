/** Shared API envelope types. These mirror the actual backend JSON contracts. */

export interface FieldError {
  field: string;
  message: string;
}

/** Error body returned by services and gateway filter-chain errors. */
export interface ApiErrorResponse {
  timestamp?: string;
  status: number;
  error: string;
  message: string;
  path: string;
  fieldErrors?: FieldError[];
}

/** Actual pagination envelope: items/page/size/totalElements/totalPages (page is 0-based). */
export interface PageResponse<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}
